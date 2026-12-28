package com.decopa.filerion.core

import java.io.IOException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.spec.SecretKeySpec

/** Expected identity must be selected independently of an untrusted record.
 * A valid older record is not evidence of the latest vault generation. */
internal data class VaultRecoveryId(val vault: UUID, val generation: Long, val id: UUID) {
    init { require(generation > 0) }
    internal val context: VaultKeyWrap.Context get() =
        VaultKeyWrap.Context(vault, generation, VaultKeyWrap.Purpose.RECOVERY, id)
}

/** Owns the fresh recovery secret until one explicit transfer or close.
 * Only the ciphertext is serializable by this class. No String representation
 * of the secret, persistence, password conversion or clipboard operation. */
internal class VaultRecoveryMaterial internal constructor(
    private val encoded: ByteArray, private var secret: ByteArray?
) : AutoCloseable {
    fun record(): ByteArray = encoded.copyOf()

    @Synchronized
    fun takeSecret(): ByteArray {
        val owned = secret ?: throw GeneralSecurityException("Vault recovery unavailable")
        secret = null
        return owned
    }

    @Synchronized
    override fun close() {
        secret?.fill(0)
        secret = null
    }

    override fun toString() = "VaultRecoveryMaterial(redacted)"
}

/** Initial portable key recovery contract, not a complete vault backup format.
 * Each newly generated 256-bit random recovery secret is used to wrap one
 * record only. No user-chosen passwords accepted at creation. Restore accepts
 * the corresponding exact 32 raw bytes, not a password or implicit KDF.
 * Caller owns supplied/returned plaintext arrays; JCA/provider copies cannot
 * be guaranteed erased. Nothing is stored or exported automatically. */
internal object VaultRecovery {
    private const val MAGIC = 0x464C5252 // FLRR
    private const val VERSION: Byte = 1
    private const val SECRET_BYTES = 32
    private const val HEADER = 4 + 1 + 16 + 8 + 16
    internal const val RECORD_BYTES = HEADER + VaultKeyWrap.SIZE

    private fun rejected() = GeneralSecurityException("Vault recovery unavailable")
    private inline fun <T> checked(action: () -> T): T = try {
        action()
    } catch (_: GeneralSecurityException) {
        throw rejected()
    } catch (_: IOException) {
        throw rejected()
    } catch (_: RuntimeException) {
        throw rejected()
    }

    private fun encode(expected: VaultRecoveryId, envelope: ByteArray): ByteArray {
        if (!VaultKeyWrap.hasShape(envelope)) throw rejected()
        return ByteBuffer.allocate(RECORD_BYTES).putInt(MAGIC).put(VERSION)
            .putLong(expected.vault.mostSignificantBits).putLong(expected.vault.leastSignificantBits)
            .putLong(expected.generation)
            .putLong(expected.id.mostSignificantBits).putLong(expected.id.leastSignificantBits)
            .put(envelope).array()
    }

    private data class Parsed(val identity: VaultRecoveryId, val sealed: ByteArray)

    private fun parse(encoded: ByteArray): Parsed {
        if (encoded.size != RECORD_BYTES) throw rejected()
        val b = ByteBuffer.wrap(encoded.copyOf())
        if (b.int != MAGIC || b.get() != VERSION) throw rejected()
        val vault = UUID(b.long, b.long)
        val generation = b.long
        val id = UUID(b.long, b.long)
        if (generation <= 0) throw rejected()
        val sealed = ByteArray(VaultKeyWrap.SIZE)
        b.get(sealed)
        if (!VaultKeyWrap.hasShape(sealed)) throw rejected()
        return Parsed(VaultRecoveryId(vault, generation, id), sealed)
    }

    /** Untrusted display metadata only; neither authentication nor freshness. */
    fun inspect(encoded: ByteArray): VaultRecoveryId = checked { parse(encoded).identity }

    private fun envelope(expected: VaultRecoveryId, encoded: ByteArray): ByteArray {
        val parsed = parse(encoded)
        if (parsed.identity != expected) throw rejected()
        return parsed.sealed
    }

    /** Explicit creation from an already authorized plaintext data key. */
    fun create(expected: VaultRecoveryId, dataKey: ByteArray): VaultRecoveryMaterial = checked {
        if (dataKey.size != SECRET_BYTES) throw rejected()
        val owned = dataKey.copyOf()
        val secret = ByteArray(SECRET_BYTES)
        var transferred = false
        try {
            SecureRandom().nextBytes(secret)
            val sealed = VaultKeyWrap.wrap(SecretKeySpec(secret, "AES"), expected.context, owned)
            val encoded = encode(expected, sealed)
            val opened = open(expected, encoded, secret)
            try {
                if (!MessageDigest.isEqual(owned, opened)) throw rejected()
            } finally { opened.fill(0) }
            VaultRecoveryMaterial(encoded, secret).also { transferred = true }
        } finally {
            owned.fill(0)
            if (!transferred) secret.fill(0)
        }
    }

    fun open(expected: VaultRecoveryId, encoded: ByteArray, secret: ByteArray): ByteArray = checked {
        if (secret.size != SECRET_BYTES) throw rejected()
        val sealed = envelope(expected, encoded)
        val owned = secret.copyOf()
        try {
            VaultKeyWrap.unwrap(SecretKeySpec(owned, "AES"), expected.context, sealed)
        } finally { owned.fill(0) }
    }

    /** Authenticate before any device provisioning. A matching new slot is
     * required; existing aliases are never replaced. The verified device
     * record still needs explicit private publication, not an implicit commit. */
    fun restoreToDevice(expected: VaultRecoveryId, encoded: ByteArray, secret: ByteArray,
                        destination: VaultDeviceSlot, keys: VaultDeviceKeys): VaultDeviceRecord = checked {
        if (destination.vault != expected.vault || destination.generation != expected.generation)
            throw rejected()
        val dataKey = open(expected, encoded, secret)
        try { keys.createRecord(destination, dataKey) }
        finally { dataKey.fill(0) }
    }
}
