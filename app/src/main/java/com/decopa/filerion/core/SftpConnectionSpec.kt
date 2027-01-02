package com.decopa.filerion.core

import java.security.MessageDigest
import java.text.Normalizer
import java.util.Base64
import java.util.Collections

/**
 * Read-only SFTP connection approval, independent of candidate SSH libraries.
 * No password, shell, network, storage, TOFU, or provider path resolution.
 * The adapter must verify this exact raw SSH public-key blob before user
 * authentication and must reject unsupported or downgraded SSH algorithms.
 * Path checks constrain lexical scope, not remote symlink resolution.
 */
internal class SftpConnectionSpec private constructor(
    val host: String,
    val port: Int,
    val username: String,
    val root: List<String>,
    private val hostKeyDigest: ByteArray
) {
    companion object {
        private const val PIN_PREFIX = "SHA256:"
        private val userPattern = Regex("[A-Za-z0-9_.@-]{1,128}")

        fun create(origin: String, username: String, folder: String,
                   independentlyVerifiedFingerprint: String): SftpConnectionSpec? {
            val (host,port) = HttpsEndpoint.parseAuthority(origin,"sftp",22) ?: return null
            if (!userPattern.matches(username) || folder.length !in 1..8192 ||
                !folder.startsWith('/') || folder.toByteArray(Charsets.UTF_8).size > 8192) return null
            val relative = folder.removePrefix("/").removeSuffix("/")
            if (folder != "/" && relative.isEmpty()) return null
            val root = if (relative.isEmpty()) emptyList() else relative.split('/')
            if (root.size > 32 || root.any { !validComponent(it) }) return null
            if (independentlyVerifiedFingerprint.length != PIN_PREFIX.length+43 ||
                !independentlyVerifiedFingerprint.startsWith(PIN_PREFIX)) return null
            val text = independentlyVerifiedFingerprint.substring(PIN_PREFIX.length)
            val digest = try { Base64.getDecoder().decode(text) }
                catch (_: IllegalArgumentException) { return null }
            if (digest.size != 32 || Base64.getEncoder().withoutPadding().encodeToString(digest) != text)
                return null
            return SftpConnectionSpec(host,port,username,
                Collections.unmodifiableList(ArrayList(root)),digest)
        }

        private fun validComponent(value: String): Boolean =
            DestinationNamePolicy.rejection(value) == null &&
                '%' !in Normalizer.normalize(value,Normalizer.Form.NFKC)
    }

    /** Exact original public key wire blob, not a certificate or display string. */
    fun matchesHostKey(blob: ByteArray): Boolean {
        if (blob.size !in 8..8192) return false
        val actual = MessageDigest.getInstance("SHA-256").digest(blob)
        return MessageDigest.isEqual(hostKeyDigest,actual)
    }

    /** Construct a relative-to-approved-root raw SFTP path, never a URI or shell command. */
    fun resource(relative: List<String>, directory: Boolean): String? {
        if (relative.size > 32-root.size || (relative.isEmpty() && !directory) ||
            relative.any { !validComponent(it) }) return null
        val path = "/" + (root+relative).joinToString("/")
        return path.takeIf { it.toByteArray(Charsets.UTF_8).size <= 8192 }
    }

    override fun toString(): String = "SftpConnectionSpec(redacted)"
}

/** Exact session-local binding to the selected SSH client public key. No
 * private key/passphrase, raw public key or reusable fingerprint is retained.
 * A different key may carry different server authorization even for the
 * same username; only an explicitly new session may change it. */
internal class SftpClientKeyBinding : AutoCloseable {
    private val nonce = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
    private var tag: ByteArray? = null
    private var retired = false

    @Synchronized fun current(): Boolean = !retired

    @Synchronized fun bind(publicKeyBlob: ByteArray?): Boolean {
        if (retired) return false
        if (publicKeyBlob == null || publicKeyBlob.size !in 8..8192) {
            close()
            return false
        }
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(nonce)
        val candidate = digest.digest(publicKeyBlob)
        try {
            val previous = tag
            if (previous == null) {
                tag = candidate.copyOf()
                return true
            }
            if (!MessageDigest.isEqual(previous,candidate)) {
                close()
                return false
            }
            return true
        } finally { candidate.fill(0) }
    }

    @Synchronized override fun close() {
        retired = true
        tag?.fill(0)
        tag = null
        nonce.fill(0)
    }
    override fun toString() = "SftpClientKeyBinding(redacted)"
}
