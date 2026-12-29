package com.example.crypto

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.google.crypto.tink.subtle.AesGcmJce
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom

data class EncryptedMediaOutput(
    val localPlainFile: File,
    val localEncryptedFile: File,
    val localThumbnailFile: File?,
    val thumbnailB64: String?,
    val mediaKeyB64: String,
    val mediaIvB64: String,
    val mime: String,
    val fileName: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
)

class MediaCryptoManager(context: Context) {
    private val appContext = context.applicationContext
    private val random = SecureRandom()

    val decryptedDir: File = File(appContext.filesDir, "decrypted_media").apply { mkdirs() }
    val encryptedDir: File = File(appContext.filesDir, "encrypted_media").apply { mkdirs() }
    val thumbnailDir: File = File(appContext.filesDir, "thumbnails").apply { mkdirs() }

    fun prepareAndEncryptUri(
        uri: Uri,
        messageId: String,
        mediaType: String,
    ): EncryptedMediaOutput {
        val resolver = appContext.contentResolver
        val rawMime = resolver.getType(uri) ?: when (mediaType) {
            "image" -> "image/jpeg"
            "video" -> "video/mp4"
            "audio" -> "audio/mp4"
            else -> "application/octet-stream"
        }
        val fileName = queryFileName(uri) ?: "${mediaType}_$messageId"
        val rawBytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Unable to read selected file")

        return prepareAndEncryptBytes(
            rawBytes = rawBytes,
            messageId = messageId,
            mediaType = mediaType,
            mime = rawMime,
            fileName = fileName,
        )
    }

    fun prepareAndEncryptFile(
        file: File,
        messageId: String,
        mediaType: String,
        mime: String,
    ): EncryptedMediaOutput {
        val rawBytes = file.readBytes()
        return prepareAndEncryptBytes(
            rawBytes = rawBytes,
            messageId = messageId,
            mediaType = mediaType,
            mime = mime,
            fileName = file.name,
        )
    }

    fun prepareAndEncryptBytes(
        rawBytes: ByteArray,
        messageId: String,
        mediaType: String,
        mime: String,
        fileName: String,
    ): EncryptedMediaOutput {
        var finalBytes = rawBytes
        var width = 0
        var height = 0
        var thumbFile: File? = null
        var thumbB64: String? = null
        var effectiveMime = mime

        if (mediaType == "image") {
            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
            if (decoded != null) {
                val scaled = scaleBitmapIfNeeded(decoded, maxDim = 1600)
                width = scaled.width
                height = scaled.height
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
                finalBytes = out.toByteArray()
                effectiveMime = "image/jpeg"

                val thumb = scaleBitmapIfNeeded(scaled, maxDim = 160)
                val thumbOut = ByteArrayOutputStream()
                thumb.compress(Bitmap.CompressFormat.JPEG, 60, thumbOut)
                val thumbBytes = thumbOut.toByteArray()
                thumbFile = File(thumbnailDir, "$messageId.jpg").apply { writeBytes(thumbBytes) }
                thumbB64 = Base64.encodeToString(thumbBytes, Base64.NO_WRAP)
            }
        }

        val plainFile = File(decryptedDir, "${messageId}_${sanitizeFileName(fileName)}")
        plainFile.writeBytes(finalBytes)

        val mediaKey = ByteArray(32).also { random.nextBytes(it) }
        val ivRef = ByteArray(12).also { random.nextBytes(it) }
        val keyB64 = Base64.encodeToString(mediaKey, Base64.NO_WRAP)
        val ivB64 = Base64.encodeToString(ivRef, Base64.NO_WRAP)

        val ciphertext = AesGcmJce(mediaKey).encrypt(finalBytes, ivRef)
        val encFile = File(encryptedDir, "$messageId.enc")
        encFile.writeBytes(ciphertext)

        return EncryptedMediaOutput(
            localPlainFile = plainFile,
            localEncryptedFile = encFile,
            localThumbnailFile = thumbFile,
            thumbnailB64 = thumbB64,
            mediaKeyB64 = keyB64,
            mediaIvB64 = ivB64,
            mime = effectiveMime,
            fileName = fileName,
            sizeBytes = finalBytes.size.toLong(),
            width = width,
            height = height,
        )
    }

    fun decryptMediaBytes(
        ciphertextBytes: ByteArray,
        mediaKeyB64: String,
        mediaIvB64: String,
        messageId: String,
        fileName: String,
    ): File {
        val key = Base64.decode(mediaKeyB64, Base64.NO_WRAP)
        val ivRef = Base64.decode(mediaIvB64, Base64.NO_WRAP)
        val plaintext = AesGcmJce(key).decrypt(ciphertextBytes, ivRef)
        val outFile = File(decryptedDir, "${messageId}_${sanitizeFileName(fileName)}")
        outFile.writeBytes(plaintext)
        return outFile
    }

    fun saveThumbnailFromBase64(messageId: String, thumbB64: String): File {
        val file = File(thumbnailDir, "$messageId.jpg")
        if (!file.exists()) {
            file.writeBytes(Base64.decode(thumbB64, Base64.NO_WRAP))
        }
        return file
    }

    private fun scaleBitmapIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val ratio = minOf(maxDim.toFloat() / w, maxDim.toFloat() / h)
        return Bitmap.createScaledBitmap(bitmap, (w * ratio).toInt().coerceAtLeast(1), (h * ratio).toInt().coerceAtLeast(1), true)
    }

    private fun queryFileName(uri: Uri): String? {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment
    }

    private fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9._\\-]"), "_").takeLast(64).ifBlank { "media.bin" }
}
