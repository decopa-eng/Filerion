package com.decopa.filerion.core

import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

/**
 * Builds a fresh per-exchange mutual TLS context with one independently enrolled
 * peer leaf certificate as the only trust anchor. The transport additionally
 * checks the exact leaf DER digest after handshake. Enrollment itself, local
 * key generation/storage and user approval are deliberately outside this class.
 * No platform-wide trust change, trust-all manager or default CA fallback.
 */
internal object PeerTlsContext {
    fun create(localKeys: KeyStore, keyPassword: CharArray, enrolledPeer: X509Certificate,
               expectedPeer: ByteArray): SSLContext {
        try {
            if (expectedPeer.size != 32) throw IOException("Invalid peer identity")
            enrolledPeer.checkValidity()
            val fingerprint = MessageDigest.getInstance("SHA-256").digest(enrolledPeer.encoded)
            try {
                if (!MessageDigest.isEqual(expectedPeer,fingerprint))
                    throw IOException("Enrolled certificate mismatch")
            } finally { fingerprint.fill(0) }

            // Require exactly one private-key identity: no ambient alias selection.
            val aliases = localKeys.aliases().toList().filter { localKeys.isKeyEntry(it) }
            if (aliases.size != 1 || localKeys.size() != 1)
                throw IOException("Unexpected local key inventory")
            val alias = aliases.single()
            if (localKeys.getKey(alias,keyPassword) !is java.security.PrivateKey)
                throw IOException("Local private key unavailable")
            val localCert = localKeys.getCertificate(alias) as? X509Certificate
                ?: throw IOException("Local certificate unavailable")
            localCert.checkValidity()
            if (MessageDigest.isEqual(localCert.encoded,enrolledPeer.encoded))
                throw IOException("Local and remote identities must differ")

            val trust = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null,null)
                setCertificateEntry("enrolled-peer",enrolledPeer)
            }
            val km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(localKeys,keyPassword)
            }
            val tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
                init(trust)
            }
            return SSLContext.getInstance("TLSv1.3").apply {
                init(km.keyManagers,tm.trustManagers,SecureRandom())
            }
        } catch (_: Exception) {
            // Provider exceptions can contain alias, certificate and storage details.
            throw IOException("Peer TLS context rejected")
        }
    }
}
