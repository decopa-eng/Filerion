package com.decopa.filerion.core

import java.util.Base64

/** Public certificate transport only. A card never establishes trust. */
internal object PeerPairingCard {
    private const val PREFIX = "FILERION-PEER-1:"
    const val MAX_TEXT = 11000

    fun encode(der: ByteArray): String? {
        if (PeerCertificateEnrollment.candidateFingerprint(der) == null) return null
        return PREFIX + Base64.getEncoder().encodeToString(der)
    }

    fun decode(text: String): ByteArray? {
        if (text.length !in PREFIX.length+4..MAX_TEXT || !text.startsWith(PREFIX)) return null
        return try {
            val encoded = text.substring(PREFIX.length)
            val der = Base64.getDecoder().decode(encoded)
            if (der.size !in 1..PeerCertificateEnrollment.MAX_DER_BYTES ||
                Base64.getEncoder().encodeToString(der) != encoded ||
                PeerCertificateEnrollment.candidateFingerprint(der) == null) null else der
        } catch (_: IllegalArgumentException) { null }
    }
}
