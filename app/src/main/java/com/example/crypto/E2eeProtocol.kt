package com.example.crypto

import android.util.Base64
import com.google.crypto.tink.subtle.AesGcmJce
import com.google.crypto.tink.subtle.Ed25519Sign
import com.google.crypto.tink.subtle.Ed25519Verify
import com.google.crypto.tink.subtle.Hkdf
import com.google.crypto.tink.subtle.X25519
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class E2eeProtocol(private val vault: KeyStoreVault) {
    private val json = Json { ignoreUnknownKeys = true }
    private val random = SecureRandom()

    fun ensureIdentityKeys(uid: String): Pair<LocalPrivateKeys, PublicKeyBundle> {
        val existing = vault.loadPrivateKeys(uid)
        val now = System.currentTimeMillis()
        if (existing != null) {
            val needsRotation = now - existing.signedPrekeyCreatedAtMs > SIGNED_PREKEY_ROTATION_MS
            val needsReplenish = existing.oneTimePrekeyPrivates.size < MIN_OTPK_THRESHOLD
            if (!needsRotation && !needsReplenish) {
                return existing to existing.toPublicBundle()
            }
            var updated = existing
            if (needsRotation) {
                val signPriv = Base64.decode(existing.identitySignPrivateB64, Base64.NO_WRAP)
                val newSpkPriv = X25519.generatePrivateKey()
                val newSpkPub = X25519.publicFromPrivate(newSpkPriv)
                val sig = Ed25519Sign(signPriv).sign(newSpkPub)
                updated = updated.copy(
                    signedPrekeyId = existing.signedPrekeyId + 1,
                    signedPrekeyPrivateB64 = b64(newSpkPriv),
                    signedPrekeyPublicB64 = b64(newSpkPub),
                    signedPrekeySignatureB64 = b64(sig),
                    signedPrekeyCreatedAtMs = now,
                )
            }
            if (needsReplenish) {
                val needed = TARGET_OTPK_COUNT - updated.oneTimePrekeyPrivates.size
                val mutable = updated.oneTimePrekeyPrivates.toMutableMap()
                repeat(needed.coerceAtLeast(0)) {
                    val priv = X25519.generatePrivateKey()
                    val pub = X25519.publicFromPrivate(priv)
                    mutable[b64(pub)] = b64(priv)
                }
                updated = updated.copy(oneTimePrekeyPrivates = mutable)
            }
            vault.savePrivateKeys(updated)
            return updated to updated.toPublicBundle()
        }

        val dhPriv = X25519.generatePrivateKey()
        val dhPub = X25519.publicFromPrivate(dhPriv)
        val signPair = Ed25519Sign.KeyPair.newKeyPair()
        val spkPriv = X25519.generatePrivateKey()
        val spkPub = X25519.publicFromPrivate(spkPriv)
        val spkSig = Ed25519Sign(signPair.privateKey).sign(spkPub)

        val otpks = LinkedHashMap<String, String>(TARGET_OTPK_COUNT)
        repeat(TARGET_OTPK_COUNT) {
            val priv = X25519.generatePrivateKey()
            val pub = X25519.publicFromPrivate(priv)
            otpks[b64(pub)] = b64(priv)
        }

        val fresh = LocalPrivateKeys(
            uid = uid,
            identityDhPrivateB64 = b64(dhPriv),
            identityDhPublicB64 = b64(dhPub),
            identitySignPrivateB64 = b64(signPair.privateKey),
            identitySignPublicB64 = b64(signPair.publicKey),
            signedPrekeyId = 1,
            signedPrekeyPrivateB64 = b64(spkPriv),
            signedPrekeyPublicB64 = b64(spkPub),
            signedPrekeySignatureB64 = b64(spkSig),
            signedPrekeyCreatedAtMs = now,
            oneTimePrekeyPrivates = otpks,
        )
        vault.savePrivateKeys(fresh)
        return fresh to fresh.toPublicBundle()
    }

    fun initiateX3dhSession(
        myUid: String,
        peerBundle: PublicKeyBundle,
    ): RatchetState {
        val myKeys = ensureIdentityKeys(myUid).first
        val peerSignPub = unb64(peerBundle.identitySignPublicB64)
        val peerSpkPub = unb64(peerBundle.signedPrekeyPublicB64)
        val peerSpkSig = unb64(peerBundle.signedPrekeySignatureB64)

        // Verify signed prekey authenticity via Ed25519
        Ed25519Verify(peerSignPub).verify(peerSpkSig, peerSpkPub)

        val myIkPriv = unb64(myKeys.identityDhPrivateB64)
        val peerIkPub = unb64(peerBundle.identityDhPublicB64)
        val ekPriv = X25519.generatePrivateKey()
        val ekPub = X25519.publicFromPrivate(ekPriv)

        val dh1 = X25519.computeSharedSecret(myIkPriv, peerSpkPub)
        val dh2 = X25519.computeSharedSecret(ekPriv, peerIkPub)
        val dh3 = X25519.computeSharedSecret(ekPriv, peerSpkPub)

        val chosenOtpk = peerBundle.oneTimePrekeys.firstOrNull()
        val ikm = if (chosenOtpk != null) {
            val dh4 = X25519.computeSharedSecret(ekPriv, unb64(chosenOtpk))
            dh1 + dh2 + dh3 + dh4
        } else {
            dh1 + dh2 + dh3
        }

        val rootAndChain = Hkdf.computeHkdf(
            "HMACSHA256",
            ikm,
            ByteArray(32),
            "ChatWave-X3DH-v1".toByteArray(Charsets.UTF_8),
            64,
        )
        val rootKey = rootAndChain.copyOfRange(0, 32)
        val sendChainKey = rootAndChain.copyOfRange(32, 64)

        val dhSendPriv = X25519.generatePrivateKey()
        val dhSendPub = X25519.publicFromPrivate(dhSendPriv)

        return RatchetState(
            peerUid = peerBundle.uid,
            peerIdentityDhB64 = peerBundle.identityDhPublicB64,
            rootKeyB64 = b64(rootKey),
            sendChainKeyB64 = b64(sendChainKey),
            recvChainKeyB64 = b64(sendChainKey),
            dhSendPrivateB64 = b64(dhSendPriv),
            dhSendPublicB64 = b64(dhSendPub),
            dhRecvPublicB64 = peerBundle.signedPrekeyPublicB64,
            pendingX3dhEphemeralB64 = b64(ekPub),
            pendingX3dhIdentityB64 = myKeys.identityDhPublicB64,
            pendingX3dhOtpkB64 = chosenOtpk,
        )
    }

    fun respondX3dhSession(
        myUid: String,
        peerUid: String,
        header: RatchetHeader,
    ): RatchetState {
        val myKeys = ensureIdentityKeys(myUid).first
        val peerIkB64 = requireNotNull(header.x3dhIdentityB64) { "Missing X3DH identity key" }
        val peerEkB64 = requireNotNull(header.x3dhEphemeralB64) { "Missing X3DH ephemeral key" }

        val myIkPriv = unb64(myKeys.identityDhPrivateB64)
        val mySpkPriv = unb64(myKeys.signedPrekeyPrivateB64)
        val peerIkPub = unb64(peerIkB64)
        val peerEkPub = unb64(peerEkB64)

        val dh1 = X25519.computeSharedSecret(mySpkPriv, peerIkPub)
        val dh2 = X25519.computeSharedSecret(myIkPriv, peerEkPub)
        val dh3 = X25519.computeSharedSecret(mySpkPriv, peerEkPub)

        val otpkPubB64 = header.x3dhOtpkB64
        val otpkPrivB64 = otpkPubB64?.let { myKeys.oneTimePrekeyPrivates[it] }
        val ikm = if (otpkPrivB64 != null) {
            val dh4 = X25519.computeSharedSecret(unb64(otpkPrivB64), peerEkPub)
            // Consume OTPK locally once used
            val remaining = myKeys.oneTimePrekeyPrivates.toMutableMap().apply { remove(otpkPubB64) }
            vault.savePrivateKeys(myKeys.copy(oneTimePrekeyPrivates = remaining))
            dh1 + dh2 + dh3 + dh4
        } else {
            dh1 + dh2 + dh3
        }

        val rootAndChain = Hkdf.computeHkdf(
            "HMACSHA256",
            ikm,
            ByteArray(32),
            "ChatWave-X3DH-v1".toByteArray(Charsets.UTF_8),
            64,
        )
        val rootKey = rootAndChain.copyOfRange(0, 32)
        val recvChainKey = rootAndChain.copyOfRange(32, 64)

        return RatchetState(
            peerUid = peerUid,
            peerIdentityDhB64 = peerIkB64,
            rootKeyB64 = b64(rootKey),
            sendChainKeyB64 = b64(recvChainKey),
            recvChainKeyB64 = b64(recvChainKey),
            dhSendPrivateB64 = myKeys.signedPrekeyPrivateB64,
            dhSendPublicB64 = myKeys.signedPrekeyPublicB64,
            dhRecvPublicB64 = header.dhPublicB64,
        )
    }

    fun ratchetEncrypt(
        state: RatchetState,
        payload: DecryptedMessagePayload,
        associatedData: String,
    ): Pair<RatchetState, EncryptedEnvelope> {
        val (nextChainKey, messageKey) = kdfChain(unb64(state.sendChainKeyB64))
        val header = RatchetHeader(
            dhPublicB64 = state.dhSendPublicB64,
            pn = state.previousN,
            n = state.sendN,
            x3dhEphemeralB64 = state.pendingX3dhEphemeralB64,
            x3dhIdentityB64 = state.pendingX3dhIdentityB64,
            x3dhOtpkB64 = state.pendingX3dhOtpkB64,
        )
        val headerJson = json.encodeToString(header)
        val aad = "$associatedData|$headerJson".toByteArray(Charsets.UTF_8)
        val plaintextBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
        val ciphertext = AesGcmJce(messageKey).encrypt(plaintextBytes, aad)
        val nonceTag = ByteArray(12).also { random.nextBytes(it) }

        val newState = state.copy(
            sendChainKeyB64 = b64(nextChainKey),
            sendN = state.sendN + 1,
            pendingX3dhEphemeralB64 = null,
            pendingX3dhIdentityB64 = null,
            pendingX3dhOtpkB64 = null,
        )
        return newState to EncryptedEnvelope(
            ciphertextB64 = b64(ciphertext),
            nonceB64 = b64(nonceTag),
            ratchetHeaderJson = headerJson,
        )
    }

    fun ratchetDecrypt(
        initialState: RatchetState,
        envelope: EncryptedEnvelope,
        associatedData: String,
    ): Pair<RatchetState, DecryptedMessagePayload> {
        val header = json.decodeFromString<RatchetHeader>(envelope.ratchetHeaderJson)
        val aad = "$associatedData|${envelope.ratchetHeaderJson}".toByteArray(Charsets.UTF_8)
        val ctBytes = unb64(envelope.ciphertextB64)

        val skippedId = "${header.dhPublicB64}:${header.n}"
        val skippedKeyB64 = initialState.skippedKeys[skippedId]
        if (skippedKeyB64 != null) {
            val pt = AesGcmJce(unb64(skippedKeyB64)).decrypt(ctBytes, aad)
            val nextSkipped = initialState.skippedKeys.toMutableMap().apply { remove(skippedId) }
            return initialState.copy(skippedKeys = nextSkipped) to json.decodeFromString(String(pt, Charsets.UTF_8))
        }

        var state = initialState
        val mutableSkipped = state.skippedKeys.toMutableMap()

        if (header.dhPublicB64 != state.dhRecvPublicB64) {
            // Skip any remaining keys in current recv chain before DH step
            var tempCk = unb64(state.recvChainKeyB64)
            var idx = state.recvN
            while (idx < header.pn && mutableSkipped.size < MAX_SKIPPED_KEYS) {
                val (nCk, mk) = kdfChain(tempCk)
                mutableSkipped["${state.dhRecvPublicB64}:$idx"] = b64(mk)
                tempCk = nCk
                idx++
            }
            // Perform DH ratchet step
            val peerDhPub = unb64(header.dhPublicB64)
            val dhRecvSecret = X25519.computeSharedSecret(unb64(state.dhSendPrivateB64), peerDhPub)
            val (rk1, recvCk) = kdfRoot(unb64(state.rootKeyB64), dhRecvSecret)

            val newSendPriv = X25519.generatePrivateKey()
            val newSendPub = X25519.publicFromPrivate(newSendPriv)
            val dhSendSecret = X25519.computeSharedSecret(newSendPriv, peerDhPub)
            val (rk2, sendCk) = kdfRoot(rk1, dhSendSecret)

            state = state.copy(
                rootKeyB64 = b64(rk2),
                sendChainKeyB64 = b64(sendCk),
                recvChainKeyB64 = b64(recvCk),
                dhSendPrivateB64 = b64(newSendPriv),
                dhSendPublicB64 = b64(newSendPub),
                dhRecvPublicB64 = header.dhPublicB64,
                previousN = state.sendN,
                sendN = 0,
                recvN = 0,
            )
        }

        var recvCk = unb64(state.recvChainKeyB64)
        var n = state.recvN
        while (n < header.n && mutableSkipped.size < MAX_SKIPPED_KEYS) {
            val (nextCk, skippedMk) = kdfChain(recvCk)
            mutableSkipped["${header.dhPublicB64}:$n"] = b64(skippedMk)
            recvCk = nextCk
            n++
        }

        val (finalCk, messageKey) = kdfChain(recvCk)
        val ptBytes = AesGcmJce(messageKey).decrypt(ctBytes, aad)
        val payload = json.decodeFromString<DecryptedMessagePayload>(String(ptBytes, Charsets.UTF_8))

        val nextState = state.copy(
            recvChainKeyB64 = b64(finalCk),
            recvN = n + 1,
            skippedKeys = mutableSkipped,
        )
        return nextState to payload
    }

    fun createGroupSenderKey(groupId: String, senderUid: String): GroupSenderKeyState {
        val chain = ByteArray(32).also { random.nextBytes(it) }
        val keyIdBytes = ByteArray(8).also { random.nextBytes(it) }
        return GroupSenderKeyState(
            groupId = groupId,
            senderUid = senderUid,
            keyId = b64(keyIdBytes),
            chainKeyB64 = b64(chain),
            iteration = 0,
        )
    }

    fun encryptWithSenderKey(
        senderState: GroupSenderKeyState,
        payload: DecryptedMessagePayload,
        associatedData: String,
    ): Pair<GroupSenderKeyState, EncryptedEnvelope> {
        val (nextChain, messageKey) = kdfChain(unb64(senderState.chainKeyB64))
        val header = RatchetHeader(
            dhPublicB64 = senderState.senderUid,
            pn = 0,
            n = senderState.iteration,
            senderKeyId = senderState.keyId,
        )
        val headerJson = json.encodeToString(header)
        val aad = "$associatedData|$headerJson".toByteArray(Charsets.UTF_8)
        val ct = AesGcmJce(messageKey).encrypt(json.encodeToString(payload).toByteArray(Charsets.UTF_8), aad)
        val nonce = ByteArray(12).also { random.nextBytes(it) }
        return senderState.copy(
            chainKeyB64 = b64(nextChain),
            iteration = senderState.iteration + 1,
        ) to EncryptedEnvelope(b64(ct), b64(nonce), headerJson)
    }

    fun decryptWithSenderKey(
        senderState: GroupSenderKeyState,
        envelope: EncryptedEnvelope,
        associatedData: String,
    ): Pair<GroupSenderKeyState, DecryptedMessagePayload> {
        val header = json.decodeFromString<RatchetHeader>(envelope.ratchetHeaderJson)
        var ck = unb64(senderState.chainKeyB64)
        var iter = senderState.iteration
        while (iter < header.n) {
            ck = kdfChain(ck).first
            iter++
        }
        val (nextCk, messageKey) = kdfChain(ck)
        val aad = "$associatedData|${envelope.ratchetHeaderJson}".toByteArray(Charsets.UTF_8)
        val pt = AesGcmJce(messageKey).decrypt(unb64(envelope.ciphertextB64), aad)
        return senderState.copy(
            chainKeyB64 = b64(nextCk),
            iteration = iter + 1,
        ) to json.decodeFromString(String(pt, Charsets.UTF_8))
    }

    /**
     * Sealed-box helper using ephemeral X25519 + HKDF + AES-256-GCM for distributing
     * sender keys or encrypting chat titles when a peer's public bundle is known.
     */
    fun sealForPublicKey(
        recipientIdentityDhPubB64: String,
        plaintext: String,
        associatedData: String,
    ): EncryptedEnvelope {
        val ekPriv = X25519.generatePrivateKey()
        val ekPub = X25519.publicFromPrivate(ekPriv)
        val shared = X25519.computeSharedSecret(ekPriv, unb64(recipientIdentityDhPubB64))
        val key = Hkdf.computeHkdf(
            "HMACSHA256",
            shared,
            ekPub,
            "ChatWave-Seal-v1".toByteArray(Charsets.UTF_8),
            32,
        )
        val header = RatchetHeader(dhPublicB64 = b64(ekPub), pn = 0, n = 0)
        val headerJson = json.encodeToString(header)
        val ct = AesGcmJce(key).encrypt(
            plaintext.toByteArray(Charsets.UTF_8),
            "$associatedData|$headerJson".toByteArray(Charsets.UTF_8),
        )
        val nonce = ByteArray(12).also { random.nextBytes(it) }
        return EncryptedEnvelope(b64(ct), b64(nonce), headerJson)
    }

    fun openSealedForMe(
        myUid: String,
        envelope: EncryptedEnvelope,
        associatedData: String,
    ): String {
        val myKeys = ensureIdentityKeys(myUid).first
        val header = json.decodeFromString<RatchetHeader>(envelope.ratchetHeaderJson)
        val ekPub = unb64(header.dhPublicB64)
        val shared = X25519.computeSharedSecret(unb64(myKeys.identityDhPrivateB64), ekPub)
        val key = Hkdf.computeHkdf(
            "HMACSHA256",
            shared,
            ekPub,
            "ChatWave-Seal-v1".toByteArray(Charsets.UTF_8),
            32,
        )
        val pt = AesGcmJce(key).decrypt(
            unb64(envelope.ciphertextB64),
            "$associatedData|${envelope.ratchetHeaderJson}".toByteArray(Charsets.UTF_8),
        )
        return String(pt, Charsets.UTF_8)
    }

    fun computeSafetyNumber(myIdentityPubB64: String, peerIdentityPubB64: String): String {
        val sorted = listOf(myIdentityPubB64, peerIdentityPubB64).sorted()
        val digest = MessageDigest.getInstance("SHA-256")
        var state = (sorted[0] + "|" + sorted[1]).toByteArray(Charsets.UTF_8)
        repeat(16) {
            state = digest.digest(state)
        }
        val digits = StringBuilder(60)
        for (i in 0 until 12) {
            val idx = (i * 2) % state.size
            val b0 = state[idx].toInt() and 0xFF
            val b1 = state[(idx + 1) % state.size].toInt() and 0xFF
            val b2 = state[(idx + 2) % state.size].toInt() and 0xFF
            val chunk = ((b0 shl 16) or (b1 shl 8) or b2) % 100000
            digits.append(chunk.toString().padStart(5, '0'))
            if (i < 11) digits.append(' ')
        }
        return digits.toString()
    }

    private fun kdfRoot(rootKey: ByteArray, dhOut: ByteArray): Pair<ByteArray, ByteArray> {
        val derived = Hkdf.computeHkdf(
            "HMACSHA256",
            dhOut,
            rootKey,
            "ChatWave-RatchetRoot-v1".toByteArray(Charsets.UTF_8),
            64,
        )
        return derived.copyOfRange(0, 32) to derived.copyOfRange(32, 64)
    }

    private fun kdfChain(chainKey: ByteArray): Pair<ByteArray, ByteArray> {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(chainKey, "HmacSHA256"))
        val messageKey = mac.doFinal(byteArrayOf(0x01))
        mac.init(SecretKeySpec(chainKey, "HmacSHA256"))
        val nextChainKey = mac.doFinal(byteArrayOf(0x02))
        return nextChainKey to messageKey
    }

    private fun LocalPrivateKeys.toPublicBundle(): PublicKeyBundle = PublicKeyBundle(
        uid = uid,
        identityDhPublicB64 = identityDhPublicB64,
        identitySignPublicB64 = identitySignPublicB64,
        signedPrekeyId = signedPrekeyId,
        signedPrekeyPublicB64 = signedPrekeyPublicB64,
        signedPrekeySignatureB64 = signedPrekeySignatureB64,
        oneTimePrekeys = oneTimePrekeyPrivates.keys.toList(),
    )

    private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unb64(value: String): ByteArray = Base64.decode(value, Base64.NO_WRAP)

    private companion object {
        const val TARGET_OTPK_COUNT = 25
        const val MIN_OTPK_THRESHOLD = 10
        const val SIGNED_PREKEY_ROTATION_MS = 7L * 24L * 60L * 60L * 1000L
        const val MAX_SKIPPED_KEYS = 50
    }
}
