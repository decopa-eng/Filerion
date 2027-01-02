package com.decopa.filerion.core

import java.io.IOException
import java.net.URI
import java.util.Base64

/** Explicit single-request Basic credential. No persistent storage, challenge negotiation,
 * automatic retry, cross-resource use, or proof of TLS. Trusted transport must validate TLS
 * and the exact request URI before sending. Caller owns and clears its input arrays.
 * Header strings and HTTP-library copies cannot be reliably erased on the JVM.
 */
internal class DavBasicCredential private constructor(
    private val target: URI, private val secret: ByteArray
) : AutoCloseable {
    private var available = true
    private var consumed = false
    private var claimed = false

    companion object {
        fun create(endpoint: HttpsEndpoint, folder: List<String>,
                   username: CharArray, password: CharArray): DavBasicCredential? =
            createTarget(endpoint,folder,true,username,password)

        fun createForFile(endpoint: HttpsEndpoint, path: List<String>,
                          username: CharArray, password: CharArray): DavBasicCredential? =
            createTarget(endpoint,path,false,username,password)

        private fun createTarget(endpoint: HttpsEndpoint, folder: List<String>, collection: Boolean,
                                 username: CharArray, password: CharArray): DavBasicCredential? {
            if (folder.size > 32 || username.size !in 1..128 || password.size !in 1..512 ||
                username.any { it.code !in 32..126 || it == ':' } ||
                password.any { it.code !in 32..126 }) return null
            val target = endpoint.resource(folder.toList(),collection) ?: return null
            val bytes = ByteArray(username.size + 1 + password.size)
            for (i in username.indices) bytes[i] = username[i].code.toByte()
            bytes[username.size] = ':'.code.toByte()
            for (i in password.indices) bytes[username.size+1+i] = password[i].code.toByte()
            return DavBasicCredential(target,bytes)
        }
    }

    /** A competing request must not close or consume the first request's credential. */
    @Synchronized internal fun tryClaim(): Boolean {
        if (!available || claimed) return false
        claimed = true
        return true
    }

    /** Ephemeral account binding only; never includes password bytes or leaves
     * the owning session. Must be evaluated before the credential is consumed. */
    @Synchronized internal fun accountTag(nonce: ByteArray): ByteArray? {
        if (!available || claimed || nonce.size != 32) return null
        val separator = secret.indexOf(':'.code.toByte())
        if (separator <= 0) return null
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        digest.update(nonce)
        digest.update(secret,0,separator)
        return digest.digest()
    }

    @Synchronized internal fun permits(uri: URI): Boolean = available && target == uri
    @Synchronized internal fun wasConsumed(): Boolean = consumed

    @Synchronized internal fun take(uri: URI): String {
        if (!available || !claimed || target != uri) {
            close()
            throw IOException("WebDAV authorization unavailable")
        }
        available = false
        val encoded = try { Base64.getEncoder().encode(secret) } finally { secret.fill(0) }
        try {
            val header = "Basic " + String(encoded,Charsets.US_ASCII)
            consumed = true
            return header
        } finally { encoded.fill(0) }
    }

    @Synchronized override fun close() {
        available = false
        secret.fill(0)
    }

    override fun toString(): String = "DavBasicCredential(redacted)"
}
