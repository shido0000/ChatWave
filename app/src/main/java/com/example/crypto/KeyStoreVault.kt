package com.example.crypto

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.crypto.tink.subtle.AesGcmJce
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

@Serializable
data class LocalPrivateKeys(
    val uid: String,
    val identityDhPrivateB64: String,
    val identityDhPublicB64: String,
    val identitySignPrivateB64: String,
    val identitySignPublicB64: String,
    val signedPrekeyId: Int,
    val signedPrekeyPrivateB64: String,
    val signedPrekeyPublicB64: String,
    val signedPrekeySignatureB64: String,
    val signedPrekeyCreatedAtMs: Long,
    val oneTimePrekeyPrivates: Map<String, String> = emptyMap(),
)

@Serializable
data class EncryptedKeyBackupEnvelope(
    val version: Int = 1,
    val uid: String,
    val saltB64: String,
    val ciphertextB64: String,
    val exportedAtMs: Long,
)

class KeyStoreVault(context: Context) {
    private val appContext = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true }
    private val secureRandom = SecureRandom()

    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            appContext,
            VAULT_FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun getOrCreateDbPassphrase(): ByteArray {
        val existing = prefs.getString(KEY_DB_PASSPHRASE, null)
        if (!existing.isNullOrBlank()) {
            return Base64.decode(existing, Base64.NO_WRAP)
        }
        val fresh = ByteArray(32).also { secureRandom.nextBytes(it) }
        prefs.edit().putString(KEY_DB_PASSPHRASE, Base64.encodeToString(fresh, Base64.NO_WRAP)).apply()
        return fresh
    }

    private fun getOrCreateStateKey(): ByteArray {
        val existing = prefs.getString(KEY_STATE_AEAD, null)
        if (!existing.isNullOrBlank()) {
            return Base64.decode(existing, Base64.NO_WRAP)
        }
        val fresh = ByteArray(32).also { secureRandom.nextBytes(it) }
        prefs.edit().putString(KEY_STATE_AEAD, Base64.encodeToString(fresh, Base64.NO_WRAP)).apply()
        return fresh
    }

    fun encryptLocalState(plaintext: String, associatedData: String): String {
        val aead = AesGcmJce(getOrCreateStateKey())
        val ct = aead.encrypt(plaintext.toByteArray(Charsets.UTF_8), associatedData.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    fun decryptLocalState(ciphertextB64: String, associatedData: String): String {
        val aead = AesGcmJce(getOrCreateStateKey())
        val pt = aead.decrypt(Base64.decode(ciphertextB64, Base64.NO_WRAP), associatedData.toByteArray(Charsets.UTF_8))
        return String(pt, Charsets.UTF_8)
    }

    fun savePrivateKeys(keys: LocalPrivateKeys) {
        val encoded = json.encodeToString(keys)
        prefs.edit().putString("$KEY_PRIV_PREFIX${keys.uid}", encoded).apply()
    }

    fun loadPrivateKeys(uid: String): LocalPrivateKeys? {
        val raw = prefs.getString("$KEY_PRIV_PREFIX$uid", null) ?: return null
        return runCatching { json.decodeFromString<LocalPrivateKeys>(raw) }.getOrNull()
    }

    fun exportEncryptedKeyBackup(uid: String, passphrase: String): String {
        require(passphrase.length >= 6) { "Passphrase must be at least 6 characters" }
        val keys = loadPrivateKeys(uid) ?: error("No E2EE keys found for user")
        val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
        val derivedKey = deriveBackupKey(passphrase, salt)
        val aead = AesGcmJce(derivedKey)
        val payload = json.encodeToString(keys).toByteArray(Charsets.UTF_8)
        val aad = "chatwave-key-backup:$uid".toByteArray(Charsets.UTF_8)
        val ct = aead.encrypt(payload, aad)
        val envelope = EncryptedKeyBackupEnvelope(
            uid = uid,
            saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            ciphertextB64 = Base64.encodeToString(ct, Base64.NO_WRAP),
            exportedAtMs = System.currentTimeMillis(),
        )
        return json.encodeToString(envelope)
    }

    fun importEncryptedKeyBackup(uid: String, rawBackupJson: String, passphrase: String): LocalPrivateKeys {
        val envelope = json.decodeFromString<EncryptedKeyBackupEnvelope>(rawBackupJson)
        require(envelope.uid == uid) { "Backup belongs to another account" }
        val salt = Base64.decode(envelope.saltB64, Base64.NO_WRAP)
        val derivedKey = deriveBackupKey(passphrase, salt)
        val aead = AesGcmJce(derivedKey)
        val aad = "chatwave-key-backup:$uid".toByteArray(Charsets.UTF_8)
        val pt = aead.decrypt(Base64.decode(envelope.ciphertextB64, Base64.NO_WRAP), aad)
        val restored = json.decodeFromString<LocalPrivateKeys>(String(pt, Charsets.UTF_8))
        savePrivateKeys(restored)
        return restored
    }

    private fun deriveBackupKey(passphrase: String, salt: ByteArray): ByteArray {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, 100_000, 256)
        return factory.generateSecret(spec).encoded
    }

    private companion object {
        const val VAULT_FILE = "chatwave_secure_vault"
        const val KEY_DB_PASSPHRASE = "sqlcipher_db_passphrase"
        const val KEY_STATE_AEAD = "session_state_aead"
        const val KEY_PRIV_PREFIX = "e2ee_priv_keys_"
    }
}
