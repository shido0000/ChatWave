package com.example.data.repository

import android.content.Context
import com.example.crypto.DecryptedMessagePayload
import com.example.crypto.E2eeProtocol
import com.example.crypto.KeyStoreVault
import com.example.data.local.AppMetaEntity
import com.example.data.local.ChatEntity
import com.example.data.local.ChatWaveDatabase
import com.example.data.local.EntitlementEntity
import com.example.data.local.MessageEntity
import com.example.data.local.ReportEntity
import com.example.data.local.UserEntity
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.notifications.NotificationHelper
import com.example.payments.PaymentProvider
import com.example.payments.PaymentResult
import com.example.payments.PremiumPlan
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

@Serializable
data class MetadataBackupBundle(
    val schemaVersion: Int = ChatWaveDatabase.SCHEMA_VERSION,
    val ownerUid: String,
    val exportedAtMs: Long,
    val chats: List<BackupChatItem>,
    val messageSummaries: List<BackupMessageItem>,
)

@Serializable
data class BackupChatItem(
    val id: String,
    val type: String,
    val title: String,
    val createdBy: String,
    val createdAt: Long,
    val membersJson: String,
    val adminsJson: String,
)

@Serializable
data class BackupMessageItem(
    val id: String,
    val chatId: String,
    val senderId: String,
    val type: String,
    val plaintextText: String,
    val createdAt: Long,
    val status: String,
)

class AdminBackupManager(
    private val appContext: Context,
    private val db: FirebaseFirestore,
    private val localDb: ChatWaveDatabase,
    private val vault: KeyStoreVault,
    private val protocol: E2eeProtocol,
    private val paymentProvider: PaymentProvider,
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val userDao = localDb.userDao()
    private val chatDao = localDb.chatDao()
    private val messageDao = localDb.messageDao()
    private val interactionDao = localDb.interactionDao()
    private val entitlementDao = localDb.entitlementDao()
    private val appMetaDao = localDb.appMetaDao()

    private val _pinUnlocked = MutableStateFlow(false)
    val pinUnlocked: StateFlow<Boolean> = _pinUnlocked.asStateFlow()

    private val _adminLogs = MutableStateFlow<List<String>>(emptyList())
    val adminLogs: StateFlow<List<String>> = _adminLogs.asStateFlow()

    /**
     * Central isAdmin() gate used by all premium/admin checks across the app.
     * Role is stored in Firestore (users.role = 'admin') and cached in Room, never SharedPreferences only.
     */
    fun observeIsAdmin(uid: String): Flow<Boolean> = combine(
        userDao.observeUser(uid),
        _pinUnlocked,
    ) { user, unlocked ->
        (user?.role == "admin") || unlocked
    }

    suspend fun isAdmin(uid: String): Boolean = withContext(Dispatchers.IO) {
        val user = userDao.getUser(uid)
        (user?.role == "admin") || _pinUnlocked.value
    }

    fun observeEntitlements(uid: String): Flow<List<EntitlementEntity>> =
        entitlementDao.observeActiveEntitlements(uid)

    fun observeHasPremiumOrAdmin(uid: String): Flow<Boolean> = combine(
        observeIsAdmin(uid),
        observeEntitlements(uid),
    ) { admin, entitlements ->
        admin || entitlements.any { it.active && (it.plan == PremiumPlan.PRO.id || it.plan == PremiumPlan.LIFETIME.id) }
    }

    fun observeReports(uid: String): Flow<List<ReportEntity>> = interactionDao.observeReports(uid)

    suspend fun verifyAdminPin(uid: String, pin: String): Boolean = withContext(Dispatchers.IO) {
        val storedHash = appMetaDao.getValue(META_ADMIN_PIN_HASH) ?: sha256(DEFAULT_ADMIN_PIN)
        val ok = sha256(pin.trim()) == storedHash
        if (ok) {
            _pinUnlocked.value = true
            appendLog("Admin console unlocked by $uid")
        } else {
            appendLog("Failed Admin PIN attempt by $uid")
        }
        ok
    }

    suspend fun changeAdminPin(newPin: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (newPin.trim().length < 4) {
            return@withContext Result.failure(IllegalArgumentException("PIN must be at least 4 characters"))
        }
        appMetaDao.setValue(AppMetaEntity(META_ADMIN_PIN_HASH, sha256(newPin.trim())))
        appendLog("Admin PIN updated")
        Result.success(Unit)
    }

    suspend fun purchasePlan(uid: String, plan: PremiumPlan): Result<EntitlementEntity> = withContext(Dispatchers.IO) {
        when (val result = paymentProvider.purchase(plan)) {
            is PaymentResult.Success -> {
                val now = System.currentTimeMillis()
                val ent = EntitlementEntity(
                    id = "$uid:${plan.id}",
                    uid = uid,
                    plan = plan.id,
                    purchaseDate = now,
                    paypalOrderId = result.paypalOrderId,
                    active = true,
                    updatedAt = now,
                    syncStatus = "synced",
                )
                entitlementDao.upsertEntitlement(ent)
                runCatching {
                    db.collection("users").document(uid).collection("entitlements").document(plan.id)
                        .set(
                            mapOf(
                                "uid" to uid,
                                "plan" to plan.id,
                                "purchaseDate" to FieldValue.serverTimestamp(),
                                "paypalOrderId" to result.paypalOrderId,
                                "active" to true,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp(),
                            ),
                        ).await()
                }.onFailure {
                    handleFirestoreError(it, OperationType.WRITE, "users/$uid/entitlements/${plan.id}")
                }
                appendLog("PayPal entitlement granted: ${plan.id} (${result.paypalOrderId})")
                Result.success(ent)
            }
            is PaymentResult.Cancelled -> Result.failure(IllegalStateException(result.reason))
            is PaymentResult.Error -> Result.failure(IllegalStateException(result.message))
        }
    }

    suspend fun restorePurchases(uid: String): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val snap = db.collection("users").document(uid).collection("entitlements").get().await()
            var restored = 0
            for (doc in snap.documents) {
                val active = doc.getBoolean("active") == true
                val plan = doc.getString("plan") ?: continue
                val orderId = doc.getString("paypalOrderId") ?: "RESTORED"
                val purchaseDate = doc.getTimestamp("purchaseDate")?.toDate()?.time ?: System.currentTimeMillis()
                if (active) {
                    entitlementDao.upsertEntitlement(
                        EntitlementEntity(
                            id = "$uid:$plan",
                            uid = uid,
                            plan = plan,
                            purchaseDate = purchaseDate,
                            paypalOrderId = orderId,
                            active = true,
                            updatedAt = System.currentTimeMillis(),
                            syncStatus = "synced",
                        ),
                    )
                    restored++
                }
            }
            appendLog("Restored $restored PayPal entitlement(s) for $uid")
            Result.success(restored)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "users/$uid/entitlements")
            Result.failure(e)
        }
    }

    /**
     * Simulates an incoming E2EE message using a real ephemeral X25519 + AES-256-GCM sealed envelope
     * encrypted for the user's public identity key, proving end-to-end decryption and notification privacy.
     */
    suspend fun simulateIncomingEncryptedMessage(
        ownerUid: String,
        chatId: String,
        senderName: String,
        plaintext: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val chat = chatDao.getChat(ownerUid, chatId) ?: return@withContext Result.failure(IllegalStateException("Select or create a chat first"))
            val members = json.decodeFromString<List<String>>(chat.membersJson)
            val peerUid = members.firstOrNull { it != ownerUid } ?: "sim_peer_${UUID.randomUUID().toString().take(6)}"
            val myBundle = protocol.ensureIdentityKeys(ownerUid).second
            val msgId = "sim_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            val payload = DecryptedMessagePayload(type = "text", text = plaintext)
            val env = protocol.sealForPublicKey(
                recipientIdentityDhPubB64 = myBundle.identityDhPublicB64,
                plaintext = json.encodeToString(payload),
                associatedData = "$chatId|$peerUid",
            )
            // Decrypt immediately on recipient side using private key in Keystore
            val decryptedJson = protocol.openSealedForMe(ownerUid, env, "$chatId|$peerUid")
            val decrypted = json.decodeFromString<DecryptedMessagePayload>(decryptedJson)
            val now = System.currentTimeMillis()
            val entity = MessageEntity(
                compositeId = "$ownerUid:$msgId",
                id = msgId,
                ownerUid = ownerUid,
                chatId = chatId,
                senderId = peerUid,
                type = "text",
                plaintextText = decrypted.text,
                ciphertext = env.ciphertextB64,
                nonce = env.nonceB64,
                ratchetHeader = env.ratchetHeaderJson,
                createdAt = now,
                status = "delivered",
                updatedAt = now,
                syncStatus = "synced",
            )
            messageDao.upsertMessage(entity)
            chatDao.upsertChat(chat.copy(lastMessagePreview = decrypted.text, lastMessageAt = now, unreadCount = chat.unreadCount + 1))
            NotificationHelper.showEncryptedMessageNotification(appContext, chatId, senderName, showSenderName = true)
            appendLog("Simulated incoming E2EE message in $chatId from $senderName (ciphertext size=${env.ciphertextB64.length})")
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun adminCreateManagedUser(displayName: String, about: String, role: String): Result<UserEntity> =
        withContext(Dispatchers.IO) {
            val uid = "managed_${UUID.randomUUID().toString().replace("-", "").take(10)}"
            val user = UserEntity(
                uid = uid,
                displayName = displayName.trim().ifBlank { "Managed User" },
                about = about.trim().ifBlank { "Created by Admin" },
                role = if (role == "admin") "admin" else "user",
                isOnline = false,
                lastSeenAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                syncStatus = "synced",
            )
            userDao.upsertUser(user)
            appendLog("Admin created local managed user ${user.displayName} ($uid)")
            Result.success(user)
        }

    suspend fun adminDeleteUser(uid: String) = withContext(Dispatchers.IO) {
        userDao.deleteUser(uid)
        appendLog("Admin removed user $uid")
    }

    suspend fun adminModerateChatDelete(ownerUid: String, chatId: String) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        chatDao.softDeleteChat(ownerUid, chatId, now, now)
        appendLog("Admin soft-deleted chat $chatId (metadata only)")
    }

    suspend fun adminResolveReport(ownerUid: String, report: ReportEntity) = withContext(Dispatchers.IO) {
        interactionDao.upsertReport(report.copy(status = "resolved"))
        runCatching {
            db.collection("reports").document(report.id)
                .update(mapOf("status" to "resolved", "updatedAt" to FieldValue.serverTimestamp()))
                .await()
        }
        appendLog("Resolved report ${report.id}")
    }

    suspend fun exportMetadataBackup(ownerUid: String): String = withContext(Dispatchers.IO) {
        val chats = chatDao.getAllChatsOnce(ownerUid).map {
            BackupChatItem(it.id, it.type, it.title, it.createdBy, it.createdAt, it.membersJson, it.adminsJson)
        }
        val messages = messageDao.getRecentMessagesForBackup(ownerUid).map {
            BackupMessageItem(it.id, it.chatId, it.senderId, it.type, it.plaintextText, it.createdAt, it.status)
        }
        val bundle = MetadataBackupBundle(
            ownerUid = ownerUid,
            exportedAtMs = System.currentTimeMillis(),
            chats = chats,
            messageSummaries = messages,
        )
        appendLog("Exported JSON backup (${chats.size} chats, ${messages.size} messages)")
        json.encodeToString(bundle)
    }

    suspend fun importMetadataBackup(ownerUid: String, rawJson: String): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val bundle = json.decodeFromString<MetadataBackupBundle>(rawJson)
            var count = 0
            for (c in bundle.chats) {
                chatDao.upsertChat(
                    ChatEntity(
                        compositeId = "$ownerUid:${c.id}",
                        id = c.id,
                        ownerUid = ownerUid,
                        type = c.type,
                        title = c.title,
                        createdBy = c.createdBy,
                        createdAt = c.createdAt,
                        membersJson = c.membersJson,
                        adminsJson = c.adminsJson,
                        updatedAt = System.currentTimeMillis(),
                        syncStatus = "synced",
                    ),
                )
                count++
            }
            for (m in bundle.messageSummaries) {
                messageDao.upsertMessage(
                    MessageEntity(
                        compositeId = "$ownerUid:${m.id}",
                        id = m.id,
                        ownerUid = ownerUid,
                        chatId = m.chatId,
                        senderId = m.senderId,
                        type = m.type,
                        plaintextText = m.plaintextText,
                        ciphertext = "restored_from_local_backup",
                        nonce = "restored_nonce",
                        ratchetHeader = "{}",
                        createdAt = m.createdAt,
                        status = m.status,
                        updatedAt = m.createdAt,
                        syncStatus = "synced",
                    ),
                )
            }
            appendLog("Imported $count chats from backup")
            Result.success(count)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun exportEncryptedKeysBackup(uid: String, passphrase: String): Result<String> = runCatching {
        vault.exportEncryptedKeyBackup(uid, passphrase).also {
            appendLog("Exported passphrase-encrypted E2EE key backup")
        }
    }

    fun importEncryptedKeysBackup(uid: String, rawJson: String, passphrase: String): Result<Unit> = runCatching {
        vault.importEncryptedKeyBackup(uid, rawJson, passphrase)
        appendLog("Restored passphrase-encrypted E2EE key backup")
    }

    private fun appendLog(entry: String) {
        _adminLogs.value = (listOf("${java.text.DateFormat.getTimeInstance().format(java.util.Date())} • $entry") + _adminLogs.value).take(100)
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest("ChatWaveSalt:$input".toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val BOOTSTRAP_ADMIN_EMAIL = "jonyperez1099@gmail.com"
        const val DEFAULT_ADMIN_PIN = "246810"
        private const val META_ADMIN_PIN_HASH = "admin_pin_hash"
    }
}
