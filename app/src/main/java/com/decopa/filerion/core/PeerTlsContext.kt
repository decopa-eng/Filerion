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
    /** Context for exactly one already validated local key handle and trust binding. */
    fun create(identity: PeerLocalIdentity, binding: PeerTrustStore.Binding): SSLContext {
        try {
            if (binding.isRevoked()) throw IOException("Peer trust revoked")
            val peer = PeerCertificateEnrollment.verify(binding.record.certificate.encoded,
                binding.record.fingerprint()) ?: throw IOException("Enrolled certificate rejected")
            if (PeerCertificateEnrollment.candidateFingerprint(identity.certificate.encoded) == null ||
                MessageDigest.isEqual(identity.certificate.publicKey.encoded,peer.publicKey.encoded))
                throw IOException("Local peer identity rejected")
            val trust = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null,null)
                setCertificateEntry("enrolled-peer",peer)
            }
            val tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
                init(trust)
            }
            val context = SSLContext.getInstance("TLSv1.3").apply {
                init(arrayOf(identity.manager(binding)),tm.trustManagers,SecureRandom())
            }
            if (binding.isRevoked()) throw IOException("Peer trust revoked")
            return context
        } catch (_: Exception) { throw IOException("Peer TLS context rejected") }
    }

    fun create(localKeys: KeyStore, keyPassword: CharArray, enrolledPeer: X509Certificate,
               expectedPeer: ByteArray): SSLContext {
        try {
            val approved = PeerCertificateEnrollment.verify(enrolledPeer.encoded,expectedPeer)
                ?: throw IOException("Enrolled certificate rejected")

            // Require exactly one private-key identity: no ambient alias selection.
            val aliases = localKeys.aliases().toList().filter { localKeys.isKeyEntry(it) }
            if (aliases.size != 1 || localKeys.size() != 1)
                throw IOException("Unexpected local key inventory")
            val alias = aliases.single()
            if (localKeys.getKey(alias,keyPassword) !is java.security.PrivateKey)
                throw IOException("Local private key unavailable")
            val localCert = localKeys.getCertificate(alias) as? X509Certificate
                ?: throw IOException("Local certificate unavailable")
            if (PeerCertificateEnrollment.candidateFingerprint(localCert.encoded) == null)
                throw IOException("Local certificate rejected")
            // Distinct certificates can still share one private key. Reject that too.
            val localPublic = localCert.publicKey.encoded ?: throw IOException("Local public key unavailable")
            val peerPublic = approved.publicKey.encoded ?: throw IOException("Peer public key unavailable")
            if (MessageDigest.isEqual(localPublic,peerPublic))
                throw IOException("Local and remote keys must differ")

            val trust = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null,null)
                setCertificateEntry("enrolled-peer",approved)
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
