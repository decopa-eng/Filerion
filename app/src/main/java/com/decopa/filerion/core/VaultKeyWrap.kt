package com.decopa.filerion.core

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small-key wrapping primitive, not an admitted vault storage format.
 * AAD binds the vault, key generation and wrapping purpose; it is not a
 * freshness guarantee. Callers own plaintext key arrays and must clear them.
 * Persistent key lifecycle, nonce-use budget and recovery admission are separate.
 */
internal object VaultKeyWrap {
    internal enum class Purpose(val wire: Byte) { DEVICE(1), RECOVERY(2) }
    internal data class Context(val vault: UUID, val generation: Long, val purpose: Purpose,
                                val binding: UUID, val profile: UUID? = null) {
        init { require(generation > 0 && (profile == null || purpose == Purpose.DEVICE)) }
    }

    private const val VERSION: Byte = 2
    private const val KEY_BYTES = 32
    private const val IV_BYTES = 12
    private const val TAG_BYTES = 16
    internal const val SIZE = 1 + IV_BYTES + KEY_BYTES + TAG_BYTES

    internal fun hasShape(envelope: ByteArray): Boolean =
        envelope.size == SIZE && envelope[0] == VERSION

    private fun aad(context: Context): ByteArray =
        ByteBuffer.allocate(4 + 1 + 1 + 16 + 8 + 16 + if (context.profile == null) 0 else 16)
            .putInt(0x464C5256) // FLRV, domain separation for key wrapping
            .put(if (context.profile == null) VERSION else 3.toByte()).put(context.purpose.wire)
            .putLong(context.vault.mostSignificantBits).putLong(context.vault.leastSignificantBits)
            .putLong(context.generation)
            .putLong(context.binding.mostSignificantBits).putLong(context.binding.leastSignificantBits)
            .apply { context.profile?.let { putLong(it.mostSignificantBits).putLong(it.leastSignificantBits) } }.array()

    private fun rejected() = GeneralSecurityException("Vault key wrap rejected")

    /** Uses the provider-generated IV; supports non-exportable AES wrapping keys.
     * The caller must supply an authorized, separately managed AES wrapping key. */
    fun wrap(wrappingKey: SecretKey, context: Context, dataKey: ByteArray): ByteArray {
        if (wrappingKey.algorithm != "AES" || dataKey.size != KEY_BYTES) throw rejected()
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, wrappingKey)
            val iv = cipher.iv
            if (iv == null || iv.size != IV_BYTES) throw rejected()
            cipher.updateAAD(aad(context))
            val sealed = cipher.doFinal(dataKey)
            if (sealed.size != KEY_BYTES + TAG_BYTES) throw rejected()
            return ByteBuffer.allocate(SIZE).put(VERSION).put(iv).put(sealed).array()
        } catch (_: GeneralSecurityException) {
            throw rejected()
        } catch (_: RuntimeException) {
            throw rejected()
        }
    }

    /** Returns the authenticated key only after tag verification, or throws.
     * The returned array is caller-owned; there is no implicit persistence. */
    fun unwrap(wrappingKey: SecretKey, context: Context, envelope: ByteArray): ByteArray {
        if (wrappingKey.algorithm != "AES" || !hasShape(envelope))
            throw rejected()
        // Work from a single bounded snapshot rather than retaining caller storage.
        val snapshot = envelope.copyOf()
        if (snapshot[0] != VERSION) throw rejected()
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, wrappingKey, GCMParameterSpec(TAG_BYTES * 8, snapshot, 1, IV_BYTES))
            cipher.updateAAD(aad(context))
            val key = cipher.doFinal(snapshot, 1 + IV_BYTES, KEY_BYTES + TAG_BYTES)
            if (key.size != KEY_BYTES) {
                key.fill(0)
                throw rejected()
            }
            return key
        } catch (_: GeneralSecurityException) {
            throw rejected()
        } catch (_: RuntimeException) {
            throw rejected()
        }
    }
}
