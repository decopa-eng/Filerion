package com.decopa.filerion.core

import com.google.crypto.tink.AccessesPartialKey
import com.google.crypto.tink.InsecureSecretKeyAccess
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.streamingaead.AesGcmHkdfStreamingKey
import com.google.crypto.tink.streamingaead.AesGcmHkdfStreamingParameters
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import com.google.crypto.tink.util.SecretBytes
import java.io.InputStream
import java.io.OutputStream

/** Isolated candidate, not a production dependency or admitted storage format.
 * Import only an already authorized random 32-byte vault data key. No key
 * persistence, password input, fallback, or claim of provider memory erasure. */
internal class TinkVaultObjectCipherCandidate private constructor(
    private val primitive: StreamingAead
) : VaultObjectCipher {
    override fun encrypting(sink: OutputStream, aad: ByteArray): OutputStream =
        primitive.newEncryptingStream(sink, aad)

    override fun decrypting(source: InputStream, aad: ByteArray): InputStream =
        primitive.newDecryptingStream(source, aad)

    companion object {
        internal const val SEGMENT_BYTES = 4096

        @AccessesPartialKey
        fun fromDataKey(dataKey: ByteArray): TinkVaultObjectCipherCandidate {
            require(dataKey.size == 32)
            val owned = dataKey.copyOf()
            try {
                StreamingAeadConfig.register()
                val parameters = AesGcmHkdfStreamingParameters.builder()
                    .setKeySizeBytes(32)
                    .setDerivedAesGcmKeySizeBytes(16)
                    .setHkdfHashType(AesGcmHkdfStreamingParameters.HashType.SHA256)
                    .setCiphertextSegmentSizeBytes(SEGMENT_BYTES)
                    .build()
                val key = AesGcmHkdfStreamingKey.create(parameters,
                    SecretBytes.copyFrom(owned, InsecureSecretKeyAccess.get()))
                val handle = KeysetHandle.newBuilder()
                    .addEntry(KeysetHandle.importKey(key).withRandomId().makePrimary())
                    .build()
                return TinkVaultObjectCipherCandidate(
                    handle.getPrimitive(RegistryConfiguration.get(), StreamingAead::class.java))
            } finally { owned.fill(0) }
        }
    }
}
