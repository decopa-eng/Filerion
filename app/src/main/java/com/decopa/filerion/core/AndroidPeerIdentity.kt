package com.decopa.filerion.core

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.IOException
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.security.auth.x500.X500Principal

/**
 * App-scoped AndroidKeyStore identity adapter. No exported key material,
 * password, software-key fallback, silent rotation or deletion. Only a trusted
 * foreground owner may explicitly request creation; ordinary reads never create.
 * Hardware-backed status and TLS provider support are not assumed.
 */
internal object AndroidPeerIdentity {
    private const val ALIAS = "filerion.peer.identity.v1"
    private const val PROVIDER = "AndroidKeyStore"
    private const val YEAR_MS = 365L*24*60*60*1000

    private fun store(): KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    @Synchronized fun load(): PeerLocalIdentity? {
        try {
            val keys = store()
            if (!keys.containsAlias(ALIAS)) return null
            val key = keys.getKey(ALIAS,null) as? PrivateKey
                ?: throw IOException("Local peer key unavailable")
            val cert = keys.getCertificate(ALIAS) as? X509Certificate
                ?: throw IOException("Local peer certificate unavailable")
            if (key.algorithm != "EC")
                throw IOException("Unexpected peer key provider")
            return PeerLocalIdentity.create(key,cert)
        } catch (_: Exception) { throw IOException("Android peer identity unavailable") }
    }

    @Synchronized fun createExplicitly(cancelled: () -> Boolean = { false }): PeerLocalIdentity {
        fun checkAuthority() {
            if (Thread.currentThread().isInterrupted ||
                (try { cancelled() } catch (_: Exception) { true }))
                throw StagedCopy.Cancelled()
        }
        try {
            checkAuthority()
            if (store().containsAlias(ALIAS)) throw IOException("Existing identity must be retained")
            val now = System.currentTimeMillis()
            val serial = BigInteger(127,SecureRandom()).setBit(126)
            val spec = KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_NONE,KeyProperties.DIGEST_SHA256)
                .setCertificateSubject(X500Principal("CN=FILERION Peer"))
                .setCertificateSerialNumber(serial)
                .setCertificateNotBefore(Date(now-60_000L))
                .setCertificateNotAfter(Date(now+YEAR_MS))
                .build()
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC,PROVIDER).apply {
                initialize(spec)
                checkAuthority()
                generateKeyPair()
            }
            return load() ?: throw IOException("Generated identity unavailable")
        } catch (_: Exception) {
            // Keep uncertain/existing entry for explicit recovery, never overwrite.
            throw IOException("Android peer identity creation failed")
        }
    }
}
