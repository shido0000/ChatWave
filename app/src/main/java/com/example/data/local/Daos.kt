package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {
    @Query("SELECT * FROM users ORDER BY displayName ASC")
    fun observeAllUsers(): Flow<List<UserEntity>>

    @Query("SELECT * FROM users WHERE uid = :uid LIMIT 1")
    fun observeUser(uid: String): Flow<UserEntity?>

    @Query("SELECT * FROM users WHERE uid = :uid LIMIT 1")
    suspend fun getUser(uid: String): UserEntity?

    @Query("SELECT * FROM users ORDER BY displayName ASC")
    suspend fun getAllUsersOnce(): List<UserEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUser(user: UserEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUsers(users: List<UserEntity>)

    @Query("DELETE FROM users WHERE uid = :uid")
    suspend fun deleteUser(uid: String)
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chats WHERE ownerUid = :ownerUid AND deletedAt IS NULL ORDER BY lastMessageAt DESC, createdAt DESC")
    fun observeChats(ownerUid: String): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats WHERE ownerUid = :ownerUid AND id = :chatId LIMIT 1")
    fun observeChat(ownerUid: String, chatId: String): Flow<ChatEntity?>

    @Query("SELECT * FROM chats WHERE ownerUid = :ownerUid AND id = :chatId LIMIT 1")
    suspend fun getChat(ownerUid: String, chatId: String): ChatEntity?

    @Query("SELECT * FROM chats WHERE ownerUid = :ownerUid")
    suspend fun getAllChatsOnce(ownerUid: String): List<ChatEntity>

    @Query("SELECT COUNT(*) FROM chats WHERE ownerUid = :ownerUid AND type = 'group' AND deletedAt IS NULL")
    suspend fun countActiveGroups(ownerUid: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChat(chat: ChatEntity)

    @Query("UPDATE chats SET unreadCount = 0 WHERE ownerUid = :ownerUid AND id = :chatId")
    suspend fun clearUnread(ownerUid: String, chatId: String)

    @Query("UPDATE chats SET securityCodeChanged = :changed WHERE ownerUid = :ownerUid AND id = :chatId")
    suspend fun setSecurityCodeChanged(ownerUid: String, chatId: String, changed: Boolean)

    @Query("UPDATE chats SET deletedAt = :deletedAt, updatedAt = :updatedAt WHERE ownerUid = :ownerUid AND id = :chatId")
    suspend fun softDeleteChat(ownerUid: String, chatId: String, deletedAt: Long, updatedAt: Long)
}

@Dao
interface MessageDao {
    @Query(
        "SELECT * FROM messages WHERE ownerUid = :ownerUid AND chatId = :chatId AND deletedForMe = 0 " +
            "ORDER BY createdAt DESC LIMIT :limit",
    )
    fun observeMessagesPaged(ownerUid: String, chatId: String, limit: Int): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE ownerUid = :ownerUid AND id = :messageId LIMIT 1")
    suspend fun getMessage(ownerUid: String, messageId: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE ownerUid = :ownerUid ORDER BY createdAt DESC LIMIT 500")
    suspend fun getRecentMessagesForBackup(ownerUid: String): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: MessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<MessageEntity>)

    @Query("UPDATE messages SET uploadProgress = :progress WHERE ownerUid = :ownerUid AND id = :messageId")
    suspend fun updateUploadProgress(ownerUid: String, messageId: String, progress: Int)

    @Query("UPDATE messages SET status = :status, syncStatus = :syncStatus, updatedAt = :updatedAt WHERE ownerUid = :ownerUid AND id = :messageId")
    suspend fun updateStatus(ownerUid: String, messageId: String, status: String, syncStatus: String, updatedAt: Long)

    @Query("UPDATE messages SET deletedForMe = 1 WHERE ownerUid = :ownerUid AND id = :messageId")
    suspend fun markDeletedForMe(ownerUid: String, messageId: String)

    @Query("UPDATE messages SET deletedAt = :deletedAt, plaintextText = '', syncStatus = :syncStatus, updatedAt = :updatedAt WHERE ownerUid = :ownerUid AND id = :messageId")
    suspend fun markDeletedForEveryone(ownerUid: String, messageId: String, deletedAt: Long, syncStatus: String, updatedAt: Long)
}

@Dao
interface CryptoStateDao {
    @Query("SELECT * FROM sessions WHERE sessionKey = :sessionKey LIMIT 1")
    suspend fun getSession(sessionKey: String): SessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: SessionEntity)

    @Query("SELECT * FROM sender_keys WHERE keyId = :keyId LIMIT 1")
    suspend fun getSenderKey(keyId: String): SenderKeyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSenderKey(senderKey: SenderKeyEntity)

    @Query("SELECT * FROM safety_numbers WHERE keyId = :keyId LIMIT 1")
    fun observeSafetyNumber(keyId: String): Flow<SafetyNumberEntity?>

    @Query("SELECT * FROM safety_numbers WHERE keyId = :keyId LIMIT 1")
    suspend fun getSafetyNumber(keyId: String): SafetyNumberEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSafetyNumber(safetyNumber: SafetyNumberEntity)
}

@Dao
interface InteractionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReadReceipt(receipt: ReadReceiptEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReaction(reaction: ReactionEntity)

    @Query("SELECT * FROM reactions WHERE ownerUid = :ownerUid AND chatId = :chatId")
    fun observeReactionsForChat(ownerUid: String, chatId: String): Flow<List<ReactionEntity>>

    @Query("SELECT * FROM reports WHERE ownerUid = :ownerUid ORDER BY createdAt DESC")
    fun observeReports(ownerUid: String): Flow<List<ReportEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReport(report: ReportEntity)
}

@Dao
interface EntitlementDao {
    @Query("SELECT * FROM entitlements WHERE uid = :uid AND active = 1")
    fun observeActiveEntitlements(uid: String): Flow<List<EntitlementEntity>>

    @Query("SELECT * FROM entitlements WHERE uid = :uid AND active = 1")
    suspend fun getActiveEntitlements(uid: String): List<EntitlementEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntitlement(entitlement: EntitlementEntity)
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM outbox_ops WHERE ownerUid = :ownerUid AND syncStatus IN ('pending', 'failed') ORDER BY createdAt ASC")
    suspend fun getPendingOps(ownerUid: String): List<OutboxOpEntity>

    @Query("SELECT COUNT(*) FROM outbox_ops WHERE ownerUid = :ownerUid AND syncStatus IN ('pending', 'sending', 'failed')")
    fun observePendingCount(ownerUid: String): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(op: OutboxOpEntity)

    @Query("UPDATE outbox_ops SET syncStatus = :status, retryCount = :retryCount, lastError = :lastError WHERE id = :id")
    suspend fun updateOpState(id: String, status: String, retryCount: Int, lastError: String?)

    @Query("DELETE FROM outbox_ops WHERE id = :id")
    suspend fun deleteOp(id: String)
}

@Dao
interface AppMetaDao {
    @Query("SELECT value FROM app_meta WHERE `key` = :key LIMIT 1")
    suspend fun getValue(key: String): String?

    @Query("SELECT value FROM app_meta WHERE `key` = :key LIMIT 1")
    fun observeValue(key: String): Flow<String?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setValue(meta: AppMetaEntity)
}
