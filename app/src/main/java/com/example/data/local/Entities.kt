package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val uid: String,
    val displayName: String,
    val photoUrl: String = "",
    val about: String = "",
    val lastSeenAt: Long = 0L,
    val isOnline: Boolean = false,
    val role: String = "user",
    val language: String = "en",
    val themeMode: String = "system",
    val blockedUidsJson: String = "[]",
    val updatedAt: Long = 0L,
    val syncStatus: String = "synced",
)

@Entity(
    tableName = "chats",
    indices = [Index(value = ["ownerUid", "lastMessageAt"])],
)
data class ChatEntity(
    @PrimaryKey val compositeId: String, // "$ownerUid:$id"
    val id: String,
    val ownerUid: String,
    val type: String, // "direct" | "group"
    val title: String,
    val photoUrl: String = "",
    val createdBy: String,
    val createdAt: Long,
    val lastMessagePreview: String = "",
    val lastMessageAt: Long = 0L,
    val unreadCount: Int = 0,
    val membersJson: String = "[]",
    val adminsJson: String = "[]",
    val securityCodeChanged: Boolean = false,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
    val syncStatus: String = "synced",
)

@Entity(
    tableName = "messages",
    indices = [Index(value = ["ownerUid", "chatId", "createdAt"])],
)
data class MessageEntity(
    @PrimaryKey val compositeId: String, // "$ownerUid:$id"
    val id: String,
    val ownerUid: String,
    val chatId: String,
    val senderId: String,
    val type: String, // text | image | video | audio | document
    val plaintextText: String = "",
    val ciphertext: String,
    val nonce: String,
    val ratchetHeader: String,
    val encryptedContentType: String = "application/json;e2ee=v1",
    val mediaCiphertextUrl: String? = null,
    val localMediaPath: String? = null,
    val localThumbnailPath: String? = null,
    val encryptedMediaKey: String? = null,
    val encryptedMediaIv: String? = null,
    val mime: String? = null,
    val fileName: String? = null,
    val sizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val uploadProgress: Int = 100, // 0..100
    val replyToId: String? = null,
    val replyPreview: String? = null,
    val reactionsJson: String = "{}", // uid -> emoji
    val createdAt: Long,
    val editedAt: Long? = null,
    val deletedAt: Long? = null,
    val deletedForMe: Boolean = false,
    val status: String = "sending", // sending | sent | delivered | read | failed
    val updatedAt: Long = 0L,
    val syncStatus: String = "pending",
)

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val sessionKey: String, // "$ownerUid:$peerUid"
    val ownerUid: String,
    val peerUid: String,
    val ratchetStateEncrypted: String,
    val updatedAt: Long,
)

@Entity(tableName = "sender_keys")
data class SenderKeyEntity(
    @PrimaryKey val keyId: String, // "$ownerUid:$groupId:$senderUid"
    val ownerUid: String,
    val groupId: String,
    val senderUid: String,
    val encryptedSenderKey: String,
    val distributionMessage: String,
    val updatedAt: Long,
)

@Entity(tableName = "read_receipts")
data class ReadReceiptEntity(
    @PrimaryKey val id: String, // "$ownerUid:$messageId:$uid"
    val ownerUid: String,
    val messageId: String,
    val chatId: String,
    val uid: String,
    val readAt: Long,
    val syncStatus: String = "pending",
)

@Entity(tableName = "reactions")
data class ReactionEntity(
    @PrimaryKey val id: String, // "$ownerUid:$messageId:$uid"
    val ownerUid: String,
    val messageId: String,
    val chatId: String,
    val uid: String,
    val emoji: String,
    val createdAt: Long,
    val syncStatus: String = "pending",
)

@Entity(tableName = "safety_numbers")
data class SafetyNumberEntity(
    @PrimaryKey val keyId: String, // "$ownerUid:$peerUid"
    val ownerUid: String,
    val peerUid: String,
    val peerIdentityKey: String,
    val safetyNumber: String,
    val verified: Boolean = false,
    val verifiedAt: Long? = null,
)

@Entity(tableName = "reports")
data class ReportEntity(
    @PrimaryKey val id: String,
    val ownerUid: String,
    val reporterUid: String,
    val targetUid: String,
    val chatId: String,
    val messageId: String? = null,
    val reason: String,
    val createdAt: Long,
    val status: String = "open",
    val syncStatus: String = "pending",
)

@Entity(tableName = "entitlements")
data class EntitlementEntity(
    @PrimaryKey val id: String, // "$uid:$plan"
    val uid: String,
    val plan: String, // free | pro | lifetime
    val purchaseDate: Long,
    val paypalOrderId: String,
    val active: Boolean = true,
    val updatedAt: Long = 0L,
    val syncStatus: String = "synced",
)

@Entity(
    tableName = "outbox_ops",
    indices = [Index(value = ["ownerUid", "syncStatus", "createdAt"])],
)
data class OutboxOpEntity(
    @PrimaryKey val id: String,
    val ownerUid: String,
    val opType: String, // send_message | edit_message | delete_message | send_reaction | send_receipt | create_chat | update_chat | create_report
    val chatId: String,
    val targetDocId: String,
    val payloadJson: String,
    val retryCount: Int = 0,
    val lastError: String? = null,
    val createdAt: Long,
    val syncStatus: String = "pending", // pending | sending | synced | failed
)

@Entity(tableName = "app_meta")
data class AppMetaEntity(
    @PrimaryKey val key: String,
    val value: String,
)
