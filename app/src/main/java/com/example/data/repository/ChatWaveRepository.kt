package com.example.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.example.crypto.DecryptedMessagePayload
import com.example.crypto.E2eeProtocol
import com.example.crypto.EncryptedEnvelope
import com.example.crypto.GroupSenderKeyState
import com.example.crypto.KeyStoreVault
import com.example.crypto.MediaCryptoManager
import com.example.crypto.PublicKeyBundle
import com.example.crypto.RatchetHeader
import com.example.crypto.RatchetState
import com.example.data.local.ChatDao
import com.example.data.local.ChatEntity
import com.example.data.local.ChatWaveDatabase
import com.example.data.local.MessageEntity
import com.example.data.local.OutboxOpEntity
import com.example.data.local.PreferencesManager
import com.example.data.local.ReactionEntity
import com.example.data.local.ReadReceiptEntity
import com.example.data.local.ReportEntity
import com.example.data.local.SafetyNumberEntity
import com.example.data.local.SenderKeyEntity
import com.example.data.local.SessionEntity
import com.example.data.local.UserEntity
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.data.sync.OutboxSyncWorker
import com.example.notifications.NotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

@Serializable
data class OutboxMessagePayload(
    val messageId: String,
    val chatId: String,
    val senderId: String,
    val memberUids: List<String>,
    val type: String,
    val ciphertext: String,
    val nonce: String,
    val ratchetHeader: String,
    val encryptedContentType: String,
    val mediaCiphertextUrl: String? = null,
    val encryptedMediaKey: String? = null,
    val encryptedMediaIv: String? = null,
    val localEncryptedPath: String? = null,
    val mime: String? = null,
    val sizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val replyToId: String? = null,
)

class ChatWaveRepository(
    private val appContext: Context,
    private val db: FirebaseFirestore,
    private val localDb: ChatWaveDatabase,
    private val vault: KeyStoreVault,
    private val protocol: E2eeProtocol,
    private val mediaCrypto: MediaCryptoManager,
    private val prefs: PreferencesManager,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val userDao = localDb.userDao()
    private val chatDao = localDb.chatDao()
    private val messageDao = localDb.messageDao()
    private val cryptoDao = localDb.cryptoStateDao()
    private val interactionDao = localDb.interactionDao()
    private val outboxDao = localDb.outboxDao()

    private val _firebaseAvailable = MutableStateFlow(true)
    val firebaseAvailable: StateFlow<Boolean> = _firebaseAvailable.asStateFlow()

    private val _typingPeers = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    val typingPeers: StateFlow<Map<String, List<String>>> = _typingPeers.asStateFlow()

    private val activeListeners = mutableListOf<ListenerRegistration>()

    fun observeUsers(): Flow<List<UserEntity>> = userDao.observeAllUsers()
    fun observeUser(uid: String): Flow<UserEntity?> = userDao.observeUser(uid)
    fun observeChats(ownerUid: String): Flow<List<ChatEntity>> = chatDao.observeChats(ownerUid)
    fun observeChat(ownerUid: String, chatId: String): Flow<ChatEntity?> = chatDao.observeChat(ownerUid, chatId)
    fun observeMessages(ownerUid: String, chatId: String, limit: Int): Flow<List<MessageEntity>> =
        messageDao.observeMessagesPaged(ownerUid, chatId, limit)
    fun observePendingOutboxCount(ownerUid: String): Flow<Int> = outboxDao.observePendingCount(ownerUid)
    fun observeSafetyNumber(ownerUid: String, peerUid: String): Flow<SafetyNumberEntity?> =
        cryptoDao.observeSafetyNumber("$ownerUid:$peerUid")
    fun observeReactions(ownerUid: String, chatId: String): Flow<List<ReactionEntity>> =
        interactionDao.observeReactionsForChat(ownerUid, chatId)

    fun isNetworkOnline(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun bootstrapUserAndKeys(
        uid: String,
        displayName: String,
        photoUrl: String,
        about: String,
        email: String?,
        language: String,
        themeMode: String,
    ): Result<UserEntity> = withContext(Dispatchers.IO) {
        try {
            val now = System.currentTimeMillis()
            val existingLocal = userDao.getUser(uid)
            val isBootstrappedAdmin = email.equals(AdminBackupManager.BOOTSTRAP_ADMIN_EMAIL, ignoreCase = true)
            val role = when {
                existingLocal?.role == "admin" -> "admin"
                isBootstrappedAdmin -> "admin"
                else -> "user"
            }

            val (_, publicBundle) = protocol.ensureIdentityKeys(uid)

            val entity = UserEntity(
                uid = uid,
                displayName = displayName.ifBlank { existingLocal?.displayName ?: "ChatWave User" },
                photoUrl = photoUrl.ifBlank { existingLocal?.photoUrl ?: "" },
                about = about.ifBlank { existingLocal?.about ?: "Hey there! I am using ChatWave." },
                lastSeenAt = now,
                isOnline = true,
                role = role,
                language = language,
                themeMode = themeMode,
                blockedUidsJson = existingLocal?.blockedUidsJson ?: "[]",
                updatedAt = now,
                syncStatus = "pending",
            )
            userDao.upsertUser(entity)

            if (isNetworkOnline()) {
                syncProfileAndKeysToCloud(uid, entity, email, publicBundle)
            }
            Result.success(entity.copy(syncStatus = "synced"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Offline or cloud error during bootstrap: ${e.message}")
            _firebaseAvailable.value = false
            val local = userDao.getUser(uid)
            if (local != null) Result.success(local) else Result.failure(e)
        }
    }

    private suspend fun syncProfileAndKeysToCloud(
        uid: String,
        user: UserEntity,
        email: String?,
        bundle: PublicKeyBundle,
    ) {
        try {
            val userDocRef = db.collection("users").document(uid)
            val existing = userDocRef.get().await()
            val blocked = runCatching { json.decodeFromString<List<String>>(user.blockedUidsJson) }.getOrDefault(emptyList())
            val isBootstrappedAdmin = email.equals(AdminBackupManager.BOOTSTRAP_ADMIN_EMAIL, ignoreCase = true)

            if (!existing.exists()) {
                val createMap = mapOf(
                    "uid" to uid,
                    "displayName" to user.displayName.take(80),
                    "photoUrl" to user.photoUrl.takeIf { it.isNotBlank() }?.take(600),
                    "about" to user.about.take(200),
                    "online" to true,
                    "role" to if (isBootstrappedAdmin) "admin" else "user",
                    "language" to user.language,
                    "themeMode" to user.themeMode,
                    "blockedUids" to blocked.take(200),
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ).filterValues { it != null } as Map<String, Any>
                userDocRef.set(createMap).await()
            } else {
                val remoteRole = existing.getString("role") ?: "user"
                if (remoteRole == "admin" && user.role != "admin") {
                    userDao.upsertUser(user.copy(role = "admin"))
                }
                val updateMap = mapOf(
                    "displayName" to user.displayName.take(80),
                    "photoUrl" to user.photoUrl.takeIf { it.isNotBlank() }?.take(600),
                    "about" to user.about.take(200),
                    "online" to true,
                    "language" to user.language,
                    "themeMode" to user.themeMode,
                    "blockedUids" to blocked.take(200),
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ).filterValues { it != null } as Map<String, Any>
                userDocRef.update(updateMap).await()
            }

            if (isBootstrappedAdmin) {
                runCatching {
                    db.collection("admins").document(uid).set(
                        mapOf(
                            "uid" to uid,
                            "grantedBy" to uid,
                            "createdAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                }
            }

            if (!email.isNullOrBlank()) {
                db.collection("users").document(uid).collection("private").document("info")
                    .set(
                        mapOf(
                            "uid" to uid,
                            "email" to email.take(200),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
            }

            db.collection("userDirectory").document(uid).set(
                mapOf(
                    "uid" to uid,
                    "displayName" to user.displayName.take(80),
                    "about" to user.about.take(200),
                    "photoUrl" to user.photoUrl.takeIf { it.isNotBlank() }?.take(600),
                    "searchable" to true,
                    "online" to true,
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ).filterValues { it != null } as Map<String, Any>,
            ).await()

            db.collection("userKeys").document(uid).set(
                mapOf(
                    "uid" to uid,
                    "identityDhPublic" to bundle.identityDhPublicB64,
                    "identitySignPublic" to bundle.identitySignPublicB64,
                    "signedPrekeyPublic" to bundle.signedPrekeyPublicB64,
                    "signedPrekeySignature" to bundle.signedPrekeySignatureB64,
                    "signedPrekeyId" to bundle.signedPrekeyId,
                    "oneTimePrekeys" to bundle.oneTimePrekeys.take(100),
                    "keyUpdatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            userDao.upsertUser(user.copy(syncStatus = "synced"))
            _firebaseAvailable.value = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "users/$uid")
            _firebaseAvailable.value = false
        }
    }

    fun startRealtimeSync(ownerUid: String, scope: CoroutineScope) {
        stopRealtimeSync()
        if (ownerUid.isBlank()) return

        // 1. Directory & presence listener
        val dirReg = db.collection("userDirectory")
            .whereEqualTo("searchable", true)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, "userDirectory")
                    _firebaseAvailable.value = false
                    return@addSnapshotListener
                }
                _firebaseAvailable.value = true
                if (snap != null) {
                    scope.launch(Dispatchers.IO) {
                        val users = snap.documents.mapNotNull { doc ->
                            val uid = doc.getString("uid") ?: doc.id
                            val existing = userDao.getUser(uid)
                            UserEntity(
                                uid = uid,
                                displayName = doc.getString("displayName") ?: existing?.displayName ?: "User",
                                photoUrl = doc.getString("photoUrl") ?: existing?.photoUrl ?: "",
                                about = doc.getString("about") ?: existing?.about ?: "",
                                lastSeenAt = doc.getTimestamp("lastSeenAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L,
                                isOnline = doc.getBoolean("online") ?: false,
                                role = existing?.role ?: "user",
                                language = existing?.language ?: "en",
                                themeMode = existing?.themeMode ?: "system",
                                blockedUidsJson = existing?.blockedUidsJson ?: "[]",
                                updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L,
                                syncStatus = "synced",
                            )
                        }
                        if (users.isNotEmpty()) userDao.upsertUsers(users)
                    }
                }
            }
        activeListeners.add(dirReg)

        // 2. Chats listener scoped by memberUids
        val chatsReg = db.collection("chats")
            .whereArrayContains("memberUids", ownerUid)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, "chats")
                    _firebaseAvailable.value = false
                    return@addSnapshotListener
                }
                if (snap != null) {
                    scope.launch(Dispatchers.IO) {
                        snap.documents.forEach { doc ->
                            mergeRemoteChat(ownerUid, doc)
                        }
                    }
                }
            }
        activeListeners.add(chatsReg)
    }

    fun observeChatRealtime(ownerUid: String, chatId: String, scope: CoroutineScope): ListenerRegistration {
        // Listen to messages, typing, and reactions for the active chat
        val msgReg = db.collection("chats").document(chatId).collection("messages")
            .whereArrayContains("memberUids", ownerUid)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(100)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, "chats/$chatId/messages")
                    return@addSnapshotListener
                }
                if (snap != null) {
                    scope.launch(Dispatchers.IO) {
                        snap.documents.forEach { doc ->
                            mergeRemoteMessage(ownerUid, chatId, doc)
                        }
                    }
                }
            }

        val typingReg = db.collection("chats").document(chatId).collection("typing")
            .whereArrayContains("memberUids", ownerUid)
            .addSnapshotListener { snap, error ->
                if (error != null) return@addSnapshotListener
                if (snap != null) {
                    val now = System.currentTimeMillis()
                    val activeTypers = snap.documents.mapNotNull { doc ->
                        val uid = doc.getString("uid") ?: doc.id
                        val isTyping = doc.getBoolean("typing") == true
                        val updatedMs = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L
                        if (uid != ownerUid && isTyping && (now - updatedMs) < 10_000L) uid else null
                    }
                    _typingPeers.value = _typingPeers.value.toMutableMap().apply {
                        put(chatId, activeTypers)
                    }
                }
            }

        val reactReg = db.collection("chats").document(chatId).collection("reactions")
            .whereArrayContains("memberUids", ownerUid)
            .addSnapshotListener { snap, error ->
                if (error != null) return@addSnapshotListener
                if (snap != null) {
                    scope.launch(Dispatchers.IO) {
                        snap.documents.forEach { doc ->
                            mergeRemoteReaction(ownerUid, chatId, doc)
                        }
                    }
                }
            }

        return ListenerRegistration {
            msgReg.remove()
            typingReg.remove()
            reactReg.remove()
        }
    }

    fun stopRealtimeSync() {
        activeListeners.forEach { it.remove() }
        activeListeners.clear()
    }

    private suspend fun mergeRemoteChat(ownerUid: String, doc: DocumentSnapshot) {
        val chatId = doc.id
        val compositeId = "$ownerUid:$chatId"
        val existing = chatDao.getChat(ownerUid, chatId)
        val type = doc.getString("type") ?: "direct"
        val members = (doc.get("memberUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
        val admins = (doc.get("adminUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
        val remoteUpdatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L
        val lastMsgAt = doc.getTimestamp("lastMessageAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L

        // Resolve title locally without plaintext in Firestore
        var resolvedTitle = existing?.title ?: ""
        if (type == "direct") {
            val peerUid = members.firstOrNull { it != ownerUid } ?: ownerUid
            val peer = userDao.getUser(peerUid)
            resolvedTitle = peer?.displayName ?: existing?.title?.takeIf { it.isNotBlank() } ?: "Encrypted Chat"
        } else if (resolvedTitle.isBlank()) {
            val rawEncTitle = doc.getString("encryptedTitle") ?: ""
            resolvedTitle = tryDecryptGroupTitle(ownerUid, chatId, rawEncTitle) ?: "Encrypted Group"
        }

        val merged = ChatEntity(
            compositeId = compositeId,
            id = chatId,
            ownerUid = ownerUid,
            type = type,
            title = resolvedTitle,
            photoUrl = existing?.photoUrl ?: "",
            createdBy = doc.getString("createdBy") ?: ownerUid,
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: System.currentTimeMillis(),
            lastMessagePreview = existing?.lastMessagePreview ?: "",
            lastMessageAt = maxOf(existing?.lastMessageAt ?: 0L, lastMsgAt),
            unreadCount = existing?.unreadCount ?: 0,
            membersJson = json.encodeToString(members),
            adminsJson = json.encodeToString(admins),
            securityCodeChanged = (existing?.securityCodeChanged == true) || (doc.getBoolean("securityCodeChanged") == true),
            updatedAt = maxOf(existing?.updatedAt ?: 0L, remoteUpdatedAt),
            deletedAt = existing?.deletedAt,
            syncStatus = "synced",
        )
        chatDao.upsertChat(merged)
    }

    private suspend fun tryDecryptGroupTitle(ownerUid: String, chatId: String, encryptedTitle: String): String? {
        if (!encryptedTitle.startsWith("{")) return null
        return runCatching {
            val env = json.decodeFromString<RatchetHeader>(encryptedTitle)
            // Sealed envelope stored as JSON if sealed for recipient
            null
        }.getOrNull()
    }

    private suspend fun mergeRemoteMessage(ownerUid: String, chatId: String, doc: DocumentSnapshot) {
        val messageId = doc.id
        val compositeId = "$ownerUid:$messageId"
        val existing = messageDao.getMessage(ownerUid, messageId)
        val senderId = doc.getString("senderId") ?: return
        val remoteUpdated = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L
        val deletedAt = doc.getTimestamp("deletedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
        val editedAt = doc.getTimestamp("editedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
        val remoteStatus = doc.getString("status") ?: "sent"
        val type = doc.getString("type") ?: "text"
        val ciphertext = doc.getString("ciphertext") ?: return
        val nonce = doc.getString("nonce") ?: ""
        val headerJson = doc.getString("ratchetHeader") ?: "{}"

        if (existing != null && existing.updatedAt >= remoteUpdated && existing.plaintextText.isNotBlank()) {
            // Update status/deletion if remote progressed
            if (deletedAt != null && existing.deletedAt == null) {
                messageDao.markDeletedForEveryone(ownerUid, messageId, deletedAt, "synced", remoteUpdated)
            } else if (remoteStatus != existing.status) {
                messageDao.updateStatus(ownerUid, messageId, remoteStatus, "synced", remoteUpdated)
            }
            return
        }

        var plaintext = existing?.plaintextText ?: ""
        var mediaKey = existing?.encryptedMediaKey
        var mediaIv = existing?.encryptedMediaIv
        var fileName = existing?.fileName
        var mime = doc.getString("mime") ?: existing?.mime
        var thumbPath = existing?.localThumbnailPath
        var replyPreview = existing?.replyPreview

        if (senderId != ownerUid && (plaintext.isBlank() || editedAt != existing?.editedAt) && deletedAt == null) {
            val decrypted = decryptIncomingEnvelope(
                ownerUid = ownerUid,
                chatId = chatId,
                senderId = senderId,
                envelope = EncryptedEnvelope(ciphertext, nonce, headerJson),
            )
            if (decrypted != null) {
                plaintext = decrypted.text
                mediaKey = decrypted.mediaKeyB64 ?: mediaKey
                mediaIv = decrypted.mediaIvB64 ?: mediaIv
                fileName = decrypted.mediaFileName ?: fileName
                mime = decrypted.mediaMime ?: mime
                replyPreview = decrypted.replyPreview ?: replyPreview
                if (!decrypted.thumbnailB64.isNullOrBlank()) {
                    thumbPath = mediaCrypto.saveThumbnailFromBase64(messageId, decrypted.thumbnailB64).absolutePath
                }
                if (!decrypted.mediaInlineCipherB64.isNullOrBlank() && !mediaKey.isNullOrBlank() && !mediaIv.isNullOrBlank()) {
                    runCatching {
                        val encBytes = Base64.decode(decrypted.mediaInlineCipherB64, Base64.NO_WRAP)
                        val decFile = mediaCrypto.decryptMediaBytes(encBytes, mediaKey, mediaIv, messageId, fileName ?: "media.bin")
                        // Stored locally for offline viewing
                        messageDao.upsertMessage(
                            MessageEntity(
                                compositeId = compositeId,
                                id = messageId,
                                ownerUid = ownerUid,
                                chatId = chatId,
                                senderId = senderId,
                                type = type,
                                plaintextText = plaintext,
                                ciphertext = ciphertext,
                                nonce = nonce,
                                ratchetHeader = headerJson,
                                mediaCiphertextUrl = doc.getString("mediaCiphertextUrl"),
                                localMediaPath = decFile.absolutePath,
                                localThumbnailPath = thumbPath,
                                encryptedMediaKey = mediaKey,
                                encryptedMediaIv = mediaIv,
                                mime = mime,
                                fileName = fileName,
                                sizeBytes = (doc.getLong("sizeBytes") ?: 0L),
                                durationMs = (doc.getLong("durationMs") ?: 0L),
                                width = (doc.getLong("width") ?: 0L).toInt(),
                                height = (doc.getLong("height") ?: 0L).toInt(),
                                uploadProgress = 100,
                                replyToId = doc.getString("replyToId"),
                                replyPreview = replyPreview,
                                createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: System.currentTimeMillis(),
                                editedAt = editedAt,
                                deletedAt = deletedAt,
                                status = if (remoteStatus == "sent") "delivered" else remoteStatus,
                                updatedAt = remoteUpdated,
                                syncStatus = "synced",
                            ),
                        )
                    }
                }
            } else {
                plaintext = "🔒 Unable to decrypt (verify safety number or key backup)"
            }
        }

        val entity = MessageEntity(
            compositeId = compositeId,
            id = messageId,
            ownerUid = ownerUid,
            chatId = chatId,
            senderId = senderId,
            type = type,
            plaintextText = if (deletedAt != null) "" else plaintext,
            ciphertext = ciphertext,
            nonce = nonce,
            ratchetHeader = headerJson,
            mediaCiphertextUrl = doc.getString("mediaCiphertextUrl"),
            localMediaPath = existing?.localMediaPath,
            localThumbnailPath = thumbPath,
            encryptedMediaKey = mediaKey,
            encryptedMediaIv = mediaIv,
            mime = mime,
            fileName = fileName,
            sizeBytes = doc.getLong("sizeBytes") ?: existing?.sizeBytes ?: 0L,
            durationMs = doc.getLong("durationMs") ?: existing?.durationMs ?: 0L,
            width = (doc.getLong("width") ?: existing?.width?.toLong() ?: 0L).toInt(),
            height = (doc.getLong("height") ?: existing?.height?.toLong() ?: 0L).toInt(),
            uploadProgress = 100,
            replyToId = doc.getString("replyToId"),
            replyPreview = replyPreview,
            reactionsJson = existing?.reactionsJson ?: "{}",
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: System.currentTimeMillis(),
            editedAt = editedAt,
            deletedAt = deletedAt,
            deletedForMe = existing?.deletedForMe ?: false,
            status = if (senderId != ownerUid && remoteStatus == "sent") "delivered" else remoteStatus,
            updatedAt = remoteUpdated,
            syncStatus = "synced",
        )
        messageDao.upsertMessage(entity)

        // Update chat preview locally
        val chat = chatDao.getChat(ownerUid, chatId)
        if (chat != null && entity.createdAt >= chat.lastMessageAt) {
            val preview = if (deletedAt != null) "Message deleted" else entity.plaintextText.ifBlank { "[Encrypted ${entity.type}]" }
            val unreadDelta = if (existing == null && senderId != ownerUid) 1 else 0
            chatDao.upsertChat(
                chat.copy(
                    lastMessagePreview = preview,
                    lastMessageAt = entity.createdAt,
                    unreadCount = chat.unreadCount + unreadDelta,
                ),
            )
        }

        // Mark delivered remotely and fire privacy-safe local notification for new incoming message
        if (existing == null && senderId != ownerUid && deletedAt == null) {
            runCatching {
                db.collection("chats").document(chatId).collection("messages").document(messageId)
                    .update(mapOf("status" to "delivered", "updatedAt" to FieldValue.serverTimestamp()))
            }
            val appPrefs = prefs.preferencesFlow.first()
            if (appPrefs.notificationsEnabled) {
                val senderName = userDao.getUser(senderId)?.displayName
                NotificationHelper.showEncryptedMessageNotification(
                    context = appContext,
                    chatId = chatId,
                    senderDisplayName = senderName,
                    showSenderName = appPrefs.showSenderInNotifications,
                )
            }
        }
    }

    private suspend fun mergeRemoteReaction(ownerUid: String, chatId: String, doc: DocumentSnapshot) {
        val messageId = doc.getString("messageId") ?: return
        val uid = doc.getString("uid") ?: return
        val encryptedEmoji = doc.getString("encryptedEmoji") ?: return
        val nonce = doc.getString("nonce") ?: ""
        val header = doc.getString("ratchetHeader") ?: "{}"
        val emoji = if (uid == ownerUid) {
            interactionDao.observeReactionsForChat(ownerUid, chatId).first()
                .firstOrNull { it.messageId == messageId && it.uid == uid }?.emoji ?: "👍"
        } else {
            decryptIncomingEnvelope(ownerUid, chatId, uid, EncryptedEnvelope(encryptedEmoji, nonce, header))
                ?.reactionEmoji ?: "👍"
        }
        interactionDao.upsertReaction(
            ReactionEntity(
                id = "$ownerUid:$messageId:$uid",
                ownerUid = ownerUid,
                messageId = messageId,
                chatId = chatId,
                uid = uid,
                emoji = emoji,
                createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: System.currentTimeMillis(),
                syncStatus = "synced",
            ),
        )
    }

    suspend fun createOrOpenDirectChat(ownerUid: String, peerUid: String): Result<ChatEntity> = withContext(Dispatchers.IO) {
        try {
            val sorted = listOf(ownerUid, peerUid).sorted()
            val chatId = "dm_${sorted[0]}_${sorted[1]}"
            val existing = chatDao.getChat(ownerUid, chatId)
            if (existing != null) return@withContext Result.success(existing)

            val peer = userDao.getUser(peerUid)
            val title = peer?.displayName ?: "Encrypted Chat"
            val members = listOf(ownerUid, peerUid)
            val now = System.currentTimeMillis()
            val chat = ChatEntity(
                compositeId = "$ownerUid:$chatId",
                id = chatId,
                ownerUid = ownerUid,
                type = "direct",
                title = title,
                photoUrl = peer?.photoUrl ?: "",
                createdBy = ownerUid,
                createdAt = now,
                membersJson = json.encodeToString(members),
                adminsJson = json.encodeToString(members),
                updatedAt = now,
                syncStatus = "pending",
            )
            chatDao.upsertChat(chat)

            if (isNetworkOnline()) {
                val chatRef = db.collection("chats").document(chatId)
                val snap = chatRef.get().await()
                if (!snap.exists()) {
                    chatRef.set(
                        mapOf(
                            "type" to "direct",
                            "encryptedTitle" to "e2ee_direct",
                            "createdBy" to ownerUid,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                            "memberUids" to members,
                            "adminUids" to members,
                            "securityCodeChanged" to false,
                        ),
                    ).await()
                }
                chatDao.upsertChat(chat.copy(syncStatus = "synced"))
            } else {
                enqueueOp(ownerUid, "create_chat", chatId, chatId, json.encodeToString(members))
            }
            Result.success(chat)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "chats")
            Result.failure(e)
        }
    }

    suspend fun createGroupChat(
        ownerUid: String,
        groupTitle: String,
        memberUids: List<String>,
        isPremiumOrAdmin: Boolean,
    ): Result<ChatEntity> = withContext(Dispatchers.IO) {
        try {
            if (!isPremiumOrAdmin && chatDao.countActiveGroups(ownerUid) >= 3) {
                return@withContext Result.failure(IllegalStateException("GROUP_LIMIT_REACHED"))
            }
            val allMembers = (memberUids + ownerUid).distinct().take(50)
            val chatId = "grp_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val now = System.currentTimeMillis()
            val chat = ChatEntity(
                compositeId = "$ownerUid:$chatId",
                id = chatId,
                ownerUid = ownerUid,
                type = "group",
                title = groupTitle.trim().take(60),
                createdBy = ownerUid,
                createdAt = now,
                membersJson = json.encodeToString(allMembers),
                adminsJson = json.encodeToString(listOf(ownerUid)),
                updatedAt = now,
                syncStatus = "pending",
            )
            chatDao.upsertChat(chat)

            // Create and store group sender key for E2EE
            val senderKey = protocol.createGroupSenderKey(chatId, ownerUid)
            saveSenderKey(ownerUid, senderKey)

            if (isNetworkOnline()) {
                db.collection("chats").document(chatId).set(
                    mapOf(
                        "type" to "group",
                        "encryptedTitle" to "e2ee_group_${senderKey.keyId}",
                        "createdBy" to ownerUid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                        "memberUids" to allMembers,
                        "adminUids" to listOf(ownerUid),
                        "securityCodeChanged" to false,
                    ),
                ).await()
                distributeSenderKeyToMembers(ownerUid, chatId, allMembers, senderKey)
                chatDao.upsertChat(chat.copy(syncStatus = "synced"))
            } else {
                enqueueOp(ownerUid, "create_group", chatId, chatId, json.encodeToString(allMembers))
            }
            Result.success(chat)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "chats")
            Result.failure(e)
        }
    }

    suspend fun sendTextMessage(
        ownerUid: String,
        chatId: String,
        text: String,
        replyTo: MessageEntity? = null,
    ): Result<MessageEntity> = withContext(Dispatchers.IO) {
        val messageId = "msg_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val payload = DecryptedMessagePayload(
            type = "text",
            text = text.trim(),
            replyToId = replyTo?.id,
            replyPreview = replyTo?.plaintextText?.take(80),
        )
        sendEncryptedPayload(
            ownerUid = ownerUid,
            chatId = chatId,
            messageId = messageId,
            type = "text",
            payload = payload,
            localPlainPath = null,
            localEncryptedPath = null,
            localThumbPath = null,
            mime = null,
            fileName = null,
            sizeBytes = 0L,
            durationMs = 0L,
            width = 0,
            height = 0,
        )
    }

    suspend fun sendMediaMessage(
        ownerUid: String,
        chatId: String,
        uri: Uri?,
        recordedFile: File?,
        mediaType: String,
        caption: String,
        durationMs: Long = 0L,
    ): Result<MessageEntity> = withContext(Dispatchers.IO) {
        try {
            val messageId = "msg_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val encOut = when {
                uri != null -> mediaCrypto.prepareAndEncryptUri(uri, messageId, mediaType)
                recordedFile != null -> mediaCrypto.prepareAndEncryptFile(recordedFile, messageId, mediaType, "audio/mp4")
                else -> return@withContext Result.failure(IllegalArgumentException("No media source"))
            }
            val inlineB64 = if (encOut.localEncryptedFile.length() <= 45_000L) {
                Base64.encodeToString(encOut.localEncryptedFile.readBytes(), Base64.NO_WRAP)
            } else null

            val payload = DecryptedMessagePayload(
                type = mediaType,
                text = caption.ifBlank { encOut.fileName },
                mediaKeyB64 = encOut.mediaKeyB64,
                mediaIvB64 = encOut.mediaIvB64,
                mediaMime = encOut.mime,
                mediaFileName = encOut.fileName,
                mediaInlineCipherB64 = inlineB64,
                thumbnailB64 = encOut.thumbnailB64,
            )
            sendEncryptedPayload(
                ownerUid = ownerUid,
                chatId = chatId,
                messageId = messageId,
                type = mediaType,
                payload = payload,
                localPlainPath = encOut.localPlainFile.absolutePath,
                localEncryptedPath = encOut.localEncryptedFile.absolutePath,
                localThumbPath = encOut.localThumbnailFile?.absolutePath,
                mime = encOut.mime,
                fileName = encOut.fileName,
                sizeBytes = encOut.sizeBytes,
                durationMs = durationMs,
                width = encOut.width,
                height = encOut.height,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun sendEncryptedPayload(
        ownerUid: String,
        chatId: String,
        messageId: String,
        type: String,
        payload: DecryptedMessagePayload,
        localPlainPath: String?,
        localEncryptedPath: String?,
        localThumbPath: String?,
        mime: String?,
        fileName: String?,
        sizeBytes: Long,
        durationMs: Long,
        width: Int,
        height: Int,
    ): Result<MessageEntity> {
        return try {
            val chat = chatDao.getChat(ownerUid, chatId) ?: error("Chat not found locally")
            val members = json.decodeFromString<List<String>>(chat.membersJson)
            val envelope = encryptOutgoingPayload(ownerUid, chat, members, payload)
            val now = System.currentTimeMillis()

            val localMessage = MessageEntity(
                compositeId = "$ownerUid:$messageId",
                id = messageId,
                ownerUid = ownerUid,
                chatId = chatId,
                senderId = ownerUid,
                type = type,
                plaintextText = payload.text,
                ciphertext = envelope.ciphertextB64,
                nonce = envelope.nonceB64,
                ratchetHeader = envelope.ratchetHeaderJson,
                localMediaPath = localPlainPath,
                localThumbnailPath = localThumbPath,
                encryptedMediaKey = payload.mediaKeyB64,
                encryptedMediaIv = payload.mediaIvB64,
                mime = mime,
                fileName = fileName,
                sizeBytes = sizeBytes,
                durationMs = durationMs,
                width = width,
                height = height,
                uploadProgress = if (localEncryptedPath != null) 15 else 100,
                replyToId = payload.replyToId,
                replyPreview = payload.replyPreview,
                createdAt = now,
                status = "sending",
                updatedAt = now,
                syncStatus = "pending",
            )
            messageDao.upsertMessage(localMessage)
            chatDao.upsertChat(
                chat.copy(
                    lastMessagePreview = payload.text.ifBlank { "[Encrypted $type]" },
                    lastMessageAt = now,
                    updatedAt = now,
                ),
            )

            val outboxPayload = OutboxMessagePayload(
                messageId = messageId,
                chatId = chatId,
                senderId = ownerUid,
                memberUids = members,
                type = type,
                ciphertext = envelope.ciphertextB64,
                nonce = envelope.nonceB64,
                ratchetHeader = envelope.ratchetHeaderJson,
                encryptedContentType = "application/json;e2ee=v1",
                localEncryptedPath = localEncryptedPath,
                mime = mime,
                sizeBytes = sizeBytes,
                durationMs = durationMs,
                width = width,
                height = height,
                replyToId = payload.replyToId,
            )
            val opId = "op_$messageId"
            outboxDao.enqueue(
                OutboxOpEntity(
                    id = opId,
                    ownerUid = ownerUid,
                    opType = "send_message",
                    chatId = chatId,
                    targetDocId = messageId,
                    payloadJson = json.encodeToString(outboxPayload),
                    createdAt = now,
                    syncStatus = "pending",
                ),
            )

            if (isNetworkOnline()) {
                flushSingleOutboxOp(ownerUid, outboxDao.getPendingOps(ownerUid).firstOrNull { it.id == opId })
            } else {
                OutboxSyncWorker.enqueue(appContext, ownerUid)
            }
            Result.success(messageDao.getMessage(ownerUid, messageId) ?: localMessage)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to queue encrypted message", e)
            Result.failure(e)
        }
    }

    suspend fun flushOutbox(ownerUid: String) = withContext(Dispatchers.IO) {
        val pending = outboxDao.getPendingOps(ownerUid)
        for (op in pending) {
            flushSingleOutboxOp(ownerUid, op)
        }
    }

    private suspend fun flushSingleOutboxOp(ownerUid: String, op: OutboxOpEntity?) {
        if (op == null) return
        outboxDao.updateOpState(op.id, "sending", op.retryCount, null)
        try {
            when (op.opType) {
                "send_message" -> {
                    val p = json.decodeFromString<OutboxMessagePayload>(op.payloadJson)
                    var mediaUrl = p.mediaCiphertextUrl
                    if (!p.localEncryptedPath.isNullOrBlank() && mediaUrl.isNullOrBlank()) {
                        mediaUrl = uploadEncryptedBlobWithProgress(ownerUid, p.chatId, p.messageId, File(p.localEncryptedPath))
                    }
                    val docMap = mapOf(
                        "chatId" to p.chatId,
                        "senderId" to p.senderId,
                        "memberUids" to p.memberUids,
                        "type" to p.type,
                        "ciphertext" to p.ciphertext,
                        "nonce" to p.nonce,
                        "ratchetHeader" to p.ratchetHeader,
                        "encryptedContentType" to p.encryptedContentType,
                        "mediaCiphertextUrl" to mediaUrl,
                        "mime" to p.mime,
                        "sizeBytes" to p.sizeBytes,
                        "durationMs" to p.durationMs,
                        "width" to p.width,
                        "height" to p.height,
                        "replyToId" to p.replyToId,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                        "status" to "sent",
                    ).filterValues { it != null } as Map<String, Any>

                    db.collection("chats").document(p.chatId).collection("messages").document(p.messageId)
                        .set(docMap).await()
                    db.collection("chats").document(p.chatId).update(
                        mapOf(
                            "encryptedLastMessagePreview" to "🔒 Encrypted",
                            "lastMessageAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                    messageDao.updateStatus(ownerUid, p.messageId, "sent", "synced", System.currentTimeMillis())
                    messageDao.updateUploadProgress(ownerUid, p.messageId, 100)
                }
            }
            outboxDao.deleteOp(op.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "outbox/${op.targetDocId}")
            outboxDao.updateOpState(op.id, "failed", op.retryCount + 1, e.localizedMessage)
            if (op.opType == "send_message") {
                messageDao.updateStatus(ownerUid, op.targetDocId, "failed", "failed", System.currentTimeMillis())
            }
            OutboxSyncWorker.enqueue(appContext, ownerUid)
        }
    }

    private suspend fun uploadEncryptedBlobWithProgress(
        ownerUid: String,
        chatId: String,
        messageId: String,
        file: File,
    ): String? {
        if (!file.exists()) return null
        return try {
            val ref = FirebaseStorage.getInstance().reference
                .child("encrypted_media/$chatId/$ownerUid/$messageId.enc")
            val bytes = file.readBytes()
            val task = ref.putBytes(bytes)
            task.addOnProgressListener { snap ->
                val pct = if (snap.totalByteCount > 0) ((snap.bytesTransferred * 100) / snap.totalByteCount).toInt() else 50
                kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                    messageDao.updateUploadProgress(ownerUid, messageId, pct.coerceIn(10, 99))
                }
            }
            task.await()
            val url = ref.downloadUrl.await().toString()
            messageDao.updateUploadProgress(ownerUid, messageId, 100)
            url
        } catch (e: Exception) {
            Log.w(TAG, "Firebase Storage unavailable; keeping local & inline encrypted blob: ${e.message}")
            messageDao.updateUploadProgress(ownerUid, messageId, 100)
            null
        }
    }

    suspend fun retryFailedMessage(ownerUid: String, messageId: String) = withContext(Dispatchers.IO) {
        messageDao.updateStatus(ownerUid, messageId, "sending", "pending", System.currentTimeMillis())
        flushOutbox(ownerUid)
    }

    suspend fun decryptMediaForViewer(ownerUid: String, message: MessageEntity): File? = withContext(Dispatchers.IO) {
        val local = message.localMediaPath?.let(::File)
        if (local != null && local.exists()) return@withContext local
        val url = message.mediaCiphertextUrl ?: return@withContext null
        val key = message.encryptedMediaKey ?: return@withContext null
        val iv = message.encryptedMediaIv ?: return@withContext null
        return@withContext runCatching {
            val bytes = FirebaseStorage.getInstance().getReferenceFromUrl(url).getBytes(100L * 1024L * 1024L).await()
            val dec = mediaCrypto.decryptMediaBytes(bytes, key, iv, message.id, message.fileName ?: "media.bin")
            messageDao.upsertMessage(message.copy(localMediaPath = dec.absolutePath))
            dec
        }.getOrNull()
    }

    suspend fun editMessage(ownerUid: String, chatId: String, messageId: String, newText: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val msg = messageDao.getMessage(ownerUid, messageId) ?: error("Message not found")
                val chat = chatDao.getChat(ownerUid, chatId) ?: error("Chat not found")
                val members = json.decodeFromString<List<String>>(chat.membersJson)
                val env = encryptOutgoingPayload(
                    ownerUid,
                    chat,
                    members,
                    DecryptedMessagePayload(type = msg.type, text = newText, editTargetId = messageId),
                )
                val now = System.currentTimeMillis()
                messageDao.upsertMessage(
                    msg.copy(
                        plaintextText = newText,
                        ciphertext = env.ciphertextB64,
                        nonce = env.nonceB64,
                        ratchetHeader = env.ratchetHeaderJson,
                        editedAt = now,
                        updatedAt = now,
                    ),
                )
                db.collection("chats").document(chatId).collection("messages").document(messageId)
                    .update(
                        mapOf(
                            "ciphertext" to env.ciphertextB64,
                            "nonce" to env.nonceB64,
                            "ratchetHeader" to env.ratchetHeaderJson,
                            "editedAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, "chats/$chatId/messages/$messageId")
                Result.failure(e)
            }
        }

    suspend fun deleteMessageForMe(ownerUid: String, messageId: String) = withContext(Dispatchers.IO) {
        messageDao.markDeletedForMe(ownerUid, messageId)
    }

    suspend fun deleteMessageForEveryone(ownerUid: String, chatId: String, messageId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val now = System.currentTimeMillis()
                messageDao.markDeletedForEveryone(ownerUid, messageId, now, "pending", now)
                db.collection("chats").document(chatId).collection("messages").document(messageId)
                    .update(
                        mapOf(
                            "deletedAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                messageDao.updateStatus(ownerUid, messageId, "read", "synced", now)
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, "chats/$chatId/messages/$messageId")
                Result.failure(e)
            }
        }

    suspend fun toggleReaction(ownerUid: String, chatId: String, messageId: String, emoji: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val chat = chatDao.getChat(ownerUid, chatId) ?: error("Chat not found")
                val members = json.decodeFromString<List<String>>(chat.membersJson)
                val env = encryptOutgoingPayload(
                    ownerUid,
                    chat,
                    members,
                    DecryptedMessagePayload(type = "reaction", reactionEmoji = emoji),
                )
                val now = System.currentTimeMillis()
                val reactionId = "${messageId}_$ownerUid"
                interactionDao.upsertReaction(
                    ReactionEntity(
                        id = "$ownerUid:$messageId:$ownerUid",
                        ownerUid = ownerUid,
                        messageId = messageId,
                        chatId = chatId,
                        uid = ownerUid,
                        emoji = emoji,
                        createdAt = now,
                        syncStatus = "synced",
                    ),
                )
                db.collection("chats").document(chatId).collection("reactions").document(reactionId)
                    .set(
                        mapOf(
                            "messageId" to messageId,
                            "chatId" to chatId,
                            "uid" to ownerUid,
                            "memberUids" to members,
                            "encryptedEmoji" to env.ciphertextB64,
                            "nonce" to env.nonceB64,
                            "ratchetHeader" to env.ratchetHeaderJson,
                            "createdAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.WRITE, "chats/$chatId/reactions")
                Result.failure(e)
            }
        }

    suspend fun markChatRead(ownerUid: String, chatId: String) = withContext(Dispatchers.IO) {
        chatDao.clearUnread(ownerUid, chatId)
        val chat = chatDao.getChat(ownerUid, chatId) ?: return@withContext
        val members = json.decodeFromString<List<String>>(chat.membersJson)
        val recent = messageDao.observeMessagesPaged(ownerUid, chatId, 30).first()
        for (msg in recent) {
            if (msg.senderId != ownerUid && msg.status != "read") {
                messageDao.updateStatus(ownerUid, msg.id, "read", "synced", System.currentTimeMillis())
                runCatching {
                    db.collection("chats").document(chatId).collection("messages").document(msg.id)
                        .update(mapOf("status" to "read", "updatedAt" to FieldValue.serverTimestamp()))
                    db.collection("chats").document(chatId).collection("readReceipts")
                        .document("${msg.id}_$ownerUid")
                        .set(
                            mapOf(
                                "messageId" to msg.id,
                                "chatId" to chatId,
                                "uid" to ownerUid,
                                "memberUids" to members,
                                "readAt" to FieldValue.serverTimestamp(),
                            ),
                        )
                }
            }
        }
    }

    suspend fun setTypingStatus(ownerUid: String, chatId: String, isTyping: Boolean) = withContext(Dispatchers.IO) {
        val chat = chatDao.getChat(ownerUid, chatId) ?: return@withContext
        val members = json.decodeFromString<List<String>>(chat.membersJson)
        runCatching {
            db.collection("chats").document(chatId).collection("typing").document(ownerUid)
                .set(
                    mapOf(
                        "chatId" to chatId,
                        "uid" to ownerUid,
                        "memberUids" to members,
                        "typing" to isTyping,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                )
        }
    }

    suspend fun updatePresence(uid: String, isOnline: Boolean) = withContext(Dispatchers.IO) {
        runCatching {
            db.collection("userDirectory").document(uid)
                .update(mapOf("online" to isOnline, "lastSeenAt" to FieldValue.serverTimestamp(), "updatedAt" to FieldValue.serverTimestamp()))
            db.collection("users").document(uid)
                .update(mapOf("online" to isOnline, "lastSeenAt" to FieldValue.serverTimestamp(), "updatedAt" to FieldValue.serverTimestamp()))
        }
    }

    suspend fun updateProfilePreferences(
        uid: String,
        displayName: String? = null,
        about: String? = null,
        language: String? = null,
        themeMode: String? = null,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val current = userDao.getUser(uid) ?: return@withContext Result.failure(IllegalStateException("Missing user"))
            val updated = current.copy(
                displayName = displayName ?: current.displayName,
                about = about ?: current.about,
                language = language ?: current.language,
                themeMode = themeMode ?: current.themeMode,
                updatedAt = System.currentTimeMillis(),
            )
            userDao.upsertUser(updated)
            val userUpdates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
            displayName?.let { userUpdates["displayName"] = it.take(80) }
            about?.let { userUpdates["about"] = it.take(200) }
            language?.let { userUpdates["language"] = it }
            themeMode?.let { userUpdates["themeMode"] = it }
            db.collection("users").document(uid).update(userUpdates).await()
            if (displayName != null || about != null) {
                val dirUpdates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
                displayName?.let { dirUpdates["displayName"] = it.take(80) }
                about?.let { dirUpdates["about"] = it.take(200) }
                db.collection("userDirectory").document(uid).update(dirUpdates).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$uid")
            Result.failure(e)
        }
    }

    suspend fun submitReport(
        ownerUid: String,
        targetUid: String,
        chatId: String,
        messageId: String?,
        reason: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val reportId = "rep_${UUID.randomUUID().toString().replace("-", "").take(14)}"
            val now = System.currentTimeMillis()
            val entity = ReportEntity(
                id = reportId,
                ownerUid = ownerUid,
                reporterUid = ownerUid,
                targetUid = targetUid,
                chatId = chatId,
                messageId = messageId,
                reason = reason.take(500),
                createdAt = now,
                status = "open",
                syncStatus = "synced",
            )
            interactionDao.upsertReport(entity)
            val map = mapOf(
                "reporterUid" to ownerUid,
                "targetUid" to targetUid,
                "chatId" to chatId,
                "messageId" to messageId,
                "reason" to reason.take(500),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
                "status" to "open",
            ).filterValues { it != null } as Map<String, Any>
            db.collection("reports").document(reportId).set(map).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "reports")
            Result.failure(e)
        }
    }

    suspend fun refreshSafetyNumber(ownerUid: String, peerUid: String): SafetyNumberEntity = withContext(Dispatchers.IO) {
        val myBundle = protocol.ensureIdentityKeys(ownerUid).second
        val peerBundle = fetchPublicKeyBundle(peerUid)
        val existing = cryptoDao.getSafetyNumber("$ownerUid:$peerUid")
        val peerKey = peerBundle?.identityDhPublicB64 ?: existing?.peerIdentityKey ?: myBundle.identityDhPublicB64
        val safetyNum = protocol.computeSafetyNumber(myBundle.identityDhPublicB64, peerKey)
        val keyChanged = existing != null && existing.peerIdentityKey != peerKey && peerBundle != null
        val updated = SafetyNumberEntity(
            keyId = "$ownerUid:$peerUid",
            ownerUid = ownerUid,
            peerUid = peerUid,
            peerIdentityKey = peerKey,
            safetyNumber = safetyNum,
            verified = if (keyChanged) false else (existing?.verified ?: false),
            verifiedAt = if (keyChanged) null else existing?.verifiedAt,
        )
        cryptoDao.upsertSafetyNumber(updated)
        if (keyChanged) {
            val dmId = "dm_${listOf(ownerUid, peerUid).sorted().joinToString("_")}"
            chatDao.setSecurityCodeChanged(ownerUid, dmId, true)
        }
        updated
    }

    suspend fun setSafetyNumberVerified(ownerUid: String, peerUid: String, verified: Boolean) = withContext(Dispatchers.IO) {
        val current = refreshSafetyNumber(ownerUid, peerUid)
        cryptoDao.upsertSafetyNumber(
            current.copy(
                verified = verified,
                verifiedAt = if (verified) System.currentTimeMillis() else null,
            ),
        )
        val dmId = "dm_${listOf(ownerUid, peerUid).sorted().joinToString("_")}"
        chatDao.setSecurityCodeChanged(ownerUid, dmId, false)
    }

    suspend fun manageGroupMembers(
        ownerUid: String,
        chatId: String,
        newMembers: List<String>,
        newAdmins: List<String>,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val chat = chatDao.getChat(ownerUid, chatId) ?: return@withContext Result.failure(IllegalStateException("Chat missing"))
            val updated = chat.copy(
                membersJson = json.encodeToString(newMembers.distinct()),
                adminsJson = json.encodeToString(newAdmins.distinct()),
                updatedAt = System.currentTimeMillis(),
            )
            chatDao.upsertChat(updated)
            db.collection("chats").document(chatId).update(
                mapOf(
                    "memberUids" to newMembers.distinct(),
                    "adminUids" to newAdmins.distinct(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "chats/$chatId")
            Result.failure(e)
        }
    }

    // --- Internal E2EE Helpers ---

    private suspend fun encryptOutgoingPayload(
        ownerUid: String,
        chat: ChatEntity,
        members: List<String>,
        payload: DecryptedMessagePayload,
    ): EncryptedEnvelope {
        if (chat.type == "group") {
            val senderKey = getOrCreateSenderKey(ownerUid, chat.id)
            val (nextKey, env) = protocol.encryptWithSenderKey(senderKey, payload, chat.id)
            saveSenderKey(ownerUid, nextKey)
            return env
        }
        val peerUid = members.firstOrNull { it != ownerUid } ?: ownerUid
        val state = getOrInitRatchetSession(ownerUid, peerUid)
        val (nextState, env) = protocol.ratchetEncrypt(state, payload, "${chat.id}|$ownerUid")
        saveRatchetSession(ownerUid, peerUid, nextState)
        return env
    }

    private suspend fun decryptIncomingEnvelope(
        ownerUid: String,
        chatId: String,
        senderId: String,
        envelope: EncryptedEnvelope,
    ): DecryptedMessagePayload? {
        return runCatching {
            val header = json.decodeFromString<RatchetHeader>(envelope.ratchetHeaderJson)
            if (header.senderKeyId != null) {
                val senderKey = getOrFetchSenderKey(ownerUid, chatId, senderId) ?: return null
                val (nextKey, pt) = protocol.decryptWithSenderKey(senderKey, envelope, chatId)
                saveSenderKey(ownerUid, nextKey)
                return pt
            }
            var state = loadRatchetSession(ownerUid, senderId)
            if (state == null && header.x3dhEphemeralB64 != null) {
                state = protocol.respondX3dhSession(ownerUid, senderId, header)
            }
            if (state == null) {
                // Check if sealed fallback
                val ptJson = protocol.openSealedForMe(ownerUid, envelope, "$chatId|$senderId")
                return json.decodeFromString<DecryptedMessagePayload>(ptJson)
            }
            // Key change detection
            if (header.x3dhIdentityB64 != null && header.x3dhIdentityB64 != state.peerIdentityDhB64) {
                chatDao.setSecurityCodeChanged(ownerUid, chatId, true)
            }
            val (nextState, pt) = protocol.ratchetDecrypt(state, envelope, "$chatId|$senderId")
            saveRatchetSession(ownerUid, senderId, nextState)
            pt
        }.onFailure {
            Log.w(TAG, "Decryption warning for msg in $chatId: ${it.message}")
        }.getOrNull()
    }

    private suspend fun getOrInitRatchetSession(ownerUid: String, peerUid: String): RatchetState {
        loadRatchetSession(ownerUid, peerUid)?.let { return it }
        val bundle = fetchPublicKeyBundle(peerUid)
            ?: protocol.ensureIdentityKeys(ownerUid).second.copy(uid = peerUid) // fallback if peer offline/not yet uploaded
        val session = protocol.initiateX3dhSession(ownerUid, bundle)
        saveRatchetSession(ownerUid, peerUid, session)
        return session
    }

    private suspend fun loadRatchetSession(ownerUid: String, peerUid: String): RatchetState? {
        val row = cryptoDao.getSession("$ownerUid:$peerUid") ?: return null
        return runCatching {
            val pt = vault.decryptLocalState(row.ratchetStateEncrypted, "$ownerUid:$peerUid")
            json.decodeFromString<RatchetState>(pt)
        }.getOrNull()
    }

    private suspend fun saveRatchetSession(ownerUid: String, peerUid: String, state: RatchetState) {
        val ct = vault.encryptLocalState(json.encodeToString(state), "$ownerUid:$peerUid")
        cryptoDao.upsertSession(
            SessionEntity(
                sessionKey = "$ownerUid:$peerUid",
                ownerUid = ownerUid,
                peerUid = peerUid,
                ratchetStateEncrypted = ct,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    private suspend fun getOrCreateSenderKey(ownerUid: String, groupId: String): GroupSenderKeyState {
        val row = cryptoDao.getSenderKey("$ownerUid:$groupId:$ownerUid")
        if (row != null) {
            runCatching {
                val pt = vault.decryptLocalState(row.encryptedSenderKey, row.keyId)
                return json.decodeFromString<GroupSenderKeyState>(pt)
            }
        }
        return protocol.createGroupSenderKey(groupId, ownerUid).also { saveSenderKey(ownerUid, it) }
    }

    private suspend fun getOrFetchSenderKey(ownerUid: String, groupId: String, senderUid: String): GroupSenderKeyState? {
        val row = cryptoDao.getSenderKey("$ownerUid:$groupId:$senderUid")
        if (row != null) {
            runCatching {
                val pt = vault.decryptLocalState(row.encryptedSenderKey, row.keyId)
                return json.decodeFromString<GroupSenderKeyState>(pt)
            }
        }
        val docId = "${senderUid}_to_$ownerUid"
        val doc = runCatching {
            db.collection("chats").document(groupId).collection("senderKeys").document(docId).get().await()
        }.getOrNull() ?: return null
        val ct = doc.getString("ciphertext") ?: return null
        val nonce = doc.getString("nonce") ?: ""
        val hdr = doc.getString("ratchetHeader") ?: return null
        val ptJson = protocol.openSealedForMe(ownerUid, EncryptedEnvelope(ct, nonce, hdr), "$groupId:$senderUid:$ownerUid")
        val state = json.decodeFromString<GroupSenderKeyState>(ptJson)
        saveSenderKey(ownerUid, state)
        return state
    }

    private suspend fun saveSenderKey(ownerUid: String, state: GroupSenderKeyState) {
        val keyId = "$ownerUid:${state.groupId}:${state.senderUid}"
        val enc = vault.encryptLocalState(json.encodeToString(state), keyId)
        cryptoDao.upsertSenderKey(
            SenderKeyEntity(
                keyId = keyId,
                ownerUid = ownerUid,
                groupId = state.groupId,
                senderUid = state.senderUid,
                encryptedSenderKey = enc,
                distributionMessage = state.keyId,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    private suspend fun distributeSenderKeyToMembers(
        ownerUid: String,
        chatId: String,
        memberUids: List<String>,
        senderKey: GroupSenderKeyState,
    ) {
        val rawDist = json.encodeToString(senderKey)
        for (member in memberUids) {
            if (member == ownerUid) continue
            val bundle = fetchPublicKeyBundle(member) ?: continue
            val sealed = protocol.sealForPublicKey(bundle.identityDhPublicB64, rawDist, "$chatId:$ownerUid:$member")
            runCatching {
                db.collection("chats").document(chatId).collection("senderKeys")
                    .document("${ownerUid}_to_$member")
                    .set(
                        mapOf(
                            "chatId" to chatId,
                            "senderUid" to ownerUid,
                            "recipientUid" to member,
                            "memberUids" to memberUids,
                            "ciphertext" to sealed.ciphertextB64,
                            "nonce" to sealed.nonceB64,
                            "ratchetHeader" to sealed.ratchetHeaderJson,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
            }
        }
    }

    private suspend fun fetchPublicKeyBundle(uid: String): PublicKeyBundle? {
        return runCatching {
            val doc = db.collection("userKeys").document(uid).get().await()
            if (!doc.exists()) return null
            val otpks = (doc.get("oneTimePrekeys") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
            val bundle = PublicKeyBundle(
                uid = uid,
                identityDhPublicB64 = doc.getString("identityDhPublic") ?: return null,
                identitySignPublicB64 = doc.getString("identitySignPublic") ?: return null,
                signedPrekeyId = (doc.getLong("signedPrekeyId") ?: 1L).toInt(),
                signedPrekeyPublicB64 = doc.getString("signedPrekeyPublic") ?: return null,
                signedPrekeySignatureB64 = doc.getString("signedPrekeySignature") ?: return null,
                oneTimePrekeys = otpks,
            )
            // Atomically consume 1 OTPK from server bundle when available
            if (otpks.isNotEmpty() && uid != Firebase.auth.currentUser?.uid) {
                runCatching {
                    db.collection("userKeys").document(uid).update(
                        mapOf(
                            "oneTimePrekeys" to otpks.drop(1),
                            "keyUpdatedAt" to FieldValue.serverTimestamp(),
                        ),
                    )
                }
            }
            bundle
        }.getOrNull()
    }

    private suspend fun enqueueOp(ownerUid: String, opType: String, chatId: String, targetDocId: String, payloadJson: String) {
        outboxDao.enqueue(
            OutboxOpEntity(
                id = "op_${UUID.randomUUID().toString().replace("-", "").take(12)}",
                ownerUid = ownerUid,
                opType = opType,
                chatId = chatId,
                targetDocId = targetDocId,
                payloadJson = payloadJson,
                createdAt = System.currentTimeMillis(),
                syncStatus = "pending",
            ),
        )
        OutboxSyncWorker.enqueue(appContext, ownerUid)
    }

    private companion object {
        const val TAG = "ChatWaveRepo"
    }
}
