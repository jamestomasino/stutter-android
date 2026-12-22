package org.tomasino.stutter.library

import java.io.File
import java.security.MessageDigest

internal fun contentHash(text: String): String {
    return MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).toHex()
}

internal fun contentHash(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(16_384)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().toHex()
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
