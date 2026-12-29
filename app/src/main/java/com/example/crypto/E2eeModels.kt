package com.example.crypto

import kotlinx.serialization.Serializable

@Serializable
data class PublicKeyBundle(
    val uid: String,
    val identityDhPublicB64: String,
    val identitySignPublicB64: String,
    val signedPrekeyId: Int,
    val signedPrekeyPublicB64: String,
    val signedPrekeySignatureB64: String,
    val oneTimePrekeys: List<String>,
)

@Serializable
data class RatchetHeader(
    val dhPublicB64: String,
    val pn: Int,
    val n: Int,
    val x3dhEphemeralB64: String? = null,
    val x3dhIdentityB64: String? = null,
    val x3dhOtpkB64: String? = null,
    val senderKeyId: String? = null,
)

@Serializable
data class RatchetState(
    val peerUid: String,
    val peerIdentityDhB64: String,
    val rootKeyB64: String,
    val sendChainKeyB64: String,
    val recvChainKeyB64: String,
    val dhSendPrivateB64: String,
    val dhSendPublicB64: String,
    val dhRecvPublicB64: String?,
    val sendN: Int = 0,
    val recvN: Int = 0,
    val previousN: Int = 0,
    val pendingX3dhEphemeralB64: String? = null,
    val pendingX3dhIdentityB64: String? = null,
    val pendingX3dhOtpkB64: String? = null,
    val skippedKeys: Map<String, String> = emptyMap(),
)

@Serializable
data class GroupSenderKeyState(
    val groupId: String,
    val senderUid: String,
    val keyId: String,
    val chainKeyB64: String,
    val iteration: Int = 0,
)

@Serializable
data class DecryptedMessagePayload(
    val type: String,
    val text: String = "",
    val replyToId: String? = null,
    val replyPreview: String? = null,
    val mediaKeyB64: String? = null,
    val mediaIvB64: String? = null,
    val mediaMime: String? = null,
    val mediaFileName: String? = null,
    val mediaInlineCipherB64: String? = null,
    val thumbnailB64: String? = null,
    val editTargetId: String? = null,
    val reactionEmoji: String? = null,
    val senderTimestampMs: Long = System.currentTimeMillis(),
)

data class EncryptedEnvelope(
    val ciphertextB64: String,
    val nonceB64: String,
    val ratchetHeaderJson: String,
)
