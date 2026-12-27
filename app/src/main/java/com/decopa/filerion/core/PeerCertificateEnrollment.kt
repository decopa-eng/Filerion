package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * Bounded import of a single exact DER certificate, only after independent
 * verification of its full SHA-256 fingerprint. Discovery or an untrusted
 * certificate's own advertised digest is NOT independent verification.
 * No storage, automatic trust, network access, or UI approval in this class.
 */
internal object PeerCertificateEnrollment {
    const val MAX_DER_BYTES = 8192
    private val digestPattern = Regex("[0-9a-f]{64}")
    private const val HEX = "0123456789abcdef"

    /** Display candidate digest for out-of-band comparison; not an approval. */
    fun candidateFingerprint(der: ByteArray): String? {
        if (der.size !in 1..MAX_DER_BYTES) return null
        return try {
            val snapshot = der.copyOf()
            parse(snapshot) ?: return null
            val digest = MessageDigest.getInstance("SHA-256").digest(snapshot)
            try {
                buildString(64) {
                    for (byte in digest) {
                        val value = byte.toInt() and 255
                        append(HEX[value ushr 4])
                        append(HEX[value and 15])
                    }
                }
            } finally { digest.fill(0) }
        } catch (_: Exception) { null }
    }

    /** The expected fingerprint must originate from a separate trusted channel. */
    fun approve(der: ByteArray, independentlyVerifiedSha256: String): X509Certificate? {
        if (der.size !in 1..MAX_DER_BYTES || !digestPattern.matches(independentlyVerifiedSha256)) return null
        return try {
            val expected = ByteArray(32) { i ->
                ((HEX.indexOf(independentlyVerifiedSha256[i*2]) shl 4) or
                    HEX.indexOf(independentlyVerifiedSha256[i*2+1])).toByte()
            }
            try { verify(der,expected) } finally { expected.fill(0) }
        } catch (_: Exception) { null }
    }

    /** Apply the same enrollment restrictions at every trust boundary.
     * The pin is independently approved, caller-owned and exactly 32 bytes.
     */
    internal fun verify(der: ByteArray, expectedPeer: ByteArray): X509Certificate? {
        if (der.size !in 1..MAX_DER_BYTES || expectedPeer.size != 32) return null
        return try {
            val snapshot = der.copyOf()
            val expected = expectedPeer.copyOf()
            val actual = MessageDigest.getInstance("SHA-256").digest(snapshot)
            try {
                if (!MessageDigest.isEqual(expected,actual)) null else parse(snapshot)
            } finally { expected.fill(0); actual.fill(0) }
        } catch (_: Exception) { null }
    }

    private fun parse(snapshot: ByteArray): X509Certificate? {
        val input = ByteArrayInputStream(snapshot)
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(input) as? X509Certificate
            ?: return null
        if (input.available() != 0 || !cert.encoded.contentEquals(snapshot)) return null
        cert.checkValidity()
        // Pair identities are end-entity certificates, not general CA roots.
        if (cert.basicConstraints != -1 || cert.hasUnsupportedCriticalExtension()) return null
        val usage = cert.keyUsage
        if (usage != null && (usage.isEmpty() || !usage[0])) return null
        return cert
    }
}
