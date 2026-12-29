package com.decopa.filerion.core

import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest

/** Hash the same stream consumed by the complete preview reader, including
 * BOM and original line endings. No second source open or content persistence. */
internal class StructuredPreviewDigest(private val source: () -> InputStream) {
    private val digest = MessageDigest.getInstance("SHA-256")
    fun open(): InputStream = DigestInputStream(source(),digest)
    // Only call after a complete, successful, closed read.
    fun finish(): String {
        val bytes = digest.digest()
        val hex = "0123456789abcdef"
        return buildString(64) {
            for (byte in bytes) {
                val n = byte.toInt() and 255
                append(hex[n ushr 4])
                append(hex[n and 15])
            }
        }
    }
}
