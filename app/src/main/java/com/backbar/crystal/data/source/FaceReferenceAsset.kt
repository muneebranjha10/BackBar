package com.backbar.crystal.data.source

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest

/** Only accepts the known reference atlas, not arbitrary images or executables. */
internal object FaceReferenceAsset {
    const val NAME = "face_scan_reference.webp"
    const val SHA256 = "93af729c51721513e69e2c83369b13e8b7cf1aace4f75b6bfc5d41184ebd8f95"
    private const val MAX_BYTES = 2 * 1024 * 1024

    fun file(context: Context): File {
        val app = context.applicationContext ?: context
        check(!app.isDeviceProtectedStorage)
        return File(app.noBackupFilesDir, NAME)
    }

    fun verified(bytes: ByteArray): Boolean = bytes.size in 1..MAX_BYTES &&
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) } == SHA256

    fun readVerified(input: java.io.InputStream): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16384)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (out.size() + n > MAX_BYTES) return null
            out.write(buffer, 0, n)
        }
        return out.toByteArray().takeIf(::verified)
    }

    fun available(context: Context): Boolean = runCatching {
        file(context).isFile || context.assets.open(NAME).use { true }
    }.getOrDefault(false)

    fun importReference(context: Context, uri: Uri): Boolean = runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use(::readVerified)
            ?: return@runCatching false
        val atomic = AtomicFile(file(context))
        val out = atomic.startWrite()
        try {
            out.write(bytes)
            atomic.finishWrite(out)
        } catch (t: Throwable) {
            atomic.failWrite(out)
            throw t
        }
        true
    }.getOrDefault(false)
}
