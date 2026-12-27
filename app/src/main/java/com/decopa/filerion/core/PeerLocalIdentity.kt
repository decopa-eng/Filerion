package com.decopa.filerion.core

import java.io.IOException
import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.X509Certificate
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager

/**
 * One exact local signing identity. No private key encoding, copying or export.
 * Provider-backed non-exportable handles are supported in principle; Android
 * provider interoperability requires its own runtime qualification.
 */
internal class PeerLocalIdentity private constructor(
    private val key: PrivateKey,
    val certificate: X509Certificate
) {
    companion object {
        fun create(key: PrivateKey, certificate: X509Certificate): PeerLocalIdentity {
            try {
                val der = certificate.encoded
                if (PeerCertificateEnrollment.candidateFingerprint(der) == null)
                    throw IOException("Local certificate rejected")
                val cert = java.security.cert.CertificateFactory.getInstance("X.509")
                    .generateCertificate(java.io.ByteArrayInputStream(der)) as X509Certificate
                val algorithm = when (cert.publicKey.algorithm) {
                    "EC" -> "SHA256withECDSA"
                    "RSA" -> "SHA256withRSA"
                    else -> throw IOException("Unsupported local key algorithm")
                }
                if (key.algorithm != cert.publicKey.algorithm) throw IOException("Local key type mismatch")
                val challenge = ByteArray(32).also { SecureRandom().nextBytes(it) }
                try {
                    val signed = Signature.getInstance(algorithm).run {
                        initSign(key); update(challenge); sign()
                    }
                    try {
                        val matches = Signature.getInstance(algorithm).run {
                            initVerify(cert.publicKey); update(challenge); verify(signed)
                        }
                        if (!matches) throw IOException("Local key mismatch")
                    } finally { signed.fill(0) }
                } finally { challenge.fill(0) }
                return PeerLocalIdentity(key,cert)
            } catch (_: Exception) { throw IOException("Peer local identity rejected") }
        }
    }

    /** A revoked binding must not select or retrieve local credentials.
     * TLS carrier separately interrupts already-started handshakes and I/O.
     */
    internal fun manager(binding: PeerTrustStore.Binding? = null): X509ExtendedKeyManager =
        object : X509ExtendedKeyManager() {
        private fun available(): Boolean = binding?.isRevoked() != true
        private val alias = "filerion-peer"
        private fun eligible(type: String?, issuers: Array<out Principal>?): Boolean =
            available() && type == certificate.publicKey.algorithm &&
                (issuers.isNullOrEmpty() || issuers.any { it == certificate.issuerX500Principal })
        private fun aliases(type: String?, issuers: Array<out Principal>?): Array<String>? =
            if (eligible(type,issuers)) arrayOf(alias) else null
        private fun choose(types: Array<out String>?, issuers: Array<out Principal>?): String? =
            if (types?.any { eligible(it,issuers) } == true) alias else null

        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) =
            aliases(keyType,issuers)
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) =
            aliases(keyType,issuers)
        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) =
            choose(keyType,issuers)
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) =
            if (eligible(keyType,issuers)) alias else null
        override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) =
            choose(keyType,issuers)
        override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) =
            if (eligible(keyType,issuers)) alias else null
        override fun getCertificateChain(alias: String?): Array<X509Certificate>? =
            if (available() && alias == this.alias) arrayOf(certificate) else null
        override fun getPrivateKey(alias: String?): PrivateKey? =
            if (available() && alias == this.alias) key else null
    }

    override fun toString(): String = "PeerLocalIdentity(redacted)"
}
