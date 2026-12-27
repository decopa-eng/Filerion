package com.decopa.filerion.core

import java.io.IOException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.SecretKey

/** A fresh slot permits recovery on a new device without replacing an old key.
 * Persisting/authorizing slots and ensuring freshness are separate contracts. */
internal data class VaultDeviceSlot(val vault: UUID, val generation: Long, val id: UUID) {
    init { require(generation > 0) }
    internal val alias: String get() = "filerion.vault.v2.$vault.$generation.$id"
    internal val context: VaultKeyWrap.Context get() =
        VaultKeyWrap.Context(vault, generation, VaultKeyWrap.Purpose.DEVICE, id)
}

/** Trusted backend: createUnused must refuse existing entries of any type.
 * Neither lookup nor failure recovery may create, replace or delete a key. */
internal interface VaultDeviceKeyStore {
    fun createUnused(slot: VaultDeviceSlot)
    fun existing(slot: VaultDeviceSlot): SecretKey?
}

/** Internal bounded record codec, not an admitted on-disk vault format.
 * Structural decode is not authentication; open against independently approved
 * slot identity before trusting any metadata. No plaintext in this record. */
internal class VaultDeviceRecord private constructor(
    val slot: VaultDeviceSlot, private val sealed: ByteArray
) {
    internal fun envelope() = sealed.copyOf()
    fun encode(): ByteArray =
        ByteBuffer.allocate(SIZE).putInt(MAGIC).put(VERSION)
            .putLong(slot.vault.mostSignificantBits).putLong(slot.vault.leastSignificantBits)
            .putLong(slot.generation)
            .putLong(slot.id.mostSignificantBits).putLong(slot.id.leastSignificantBits)
            .put(sealed).array()

    companion object {
        private const val MAGIC = 0x464C5244 // FLRD
        private const val VERSION: Byte = 1
        internal const val SIZE = 4 + 1 + 16 + 8 + 16 + VaultKeyWrap.SIZE

        internal fun create(slot: VaultDeviceSlot, envelope: ByteArray): VaultDeviceRecord {
            require(envelope.size == VaultKeyWrap.SIZE)
            val owned = envelope.copyOf()
            require(VaultKeyWrap.hasShape(owned))
            return VaultDeviceRecord(slot, owned)
        }

        fun decode(bytes: ByteArray): VaultDeviceRecord? {
            if (bytes.size != SIZE) return null
            val b = ByteBuffer.wrap(bytes.copyOf())
            if (b.int != MAGIC || b.get() != VERSION) return null
            val vault = UUID(b.long, b.long)
            val generation = b.long
            if (generation <= 0) return null
            val id = UUID(b.long, b.long)
            val envelope = ByteArray(VaultKeyWrap.SIZE)
            b.get(envelope)
            if (!VaultKeyWrap.hasShape(envelope)) return null
            return VaultDeviceRecord(VaultDeviceSlot(vault, generation, id), envelope)
        }
    }
}

/** Unwired lifecycle boundary. One wrap attempt per freshly provisioned slot:
 * no rewrapping an existing alias, even after interruption or verification
 * failure. A future authorized caller must persist the verified record without
 * overwriting prior generations and independently establish freshness.
 * The caller owns the supplied and returned plaintext key arrays. */
internal class VaultDeviceKeys(private val store: VaultDeviceKeyStore) {
    private fun rejected() = GeneralSecurityException("Vault device key unavailable")
    private inline fun <T> checked(action: () -> T): T = try {
        action()
    } catch (_: GeneralSecurityException) {
        throw rejected()
    } catch (_: IOException) {
        throw rejected()
    } catch (_: RuntimeException) {
        throw rejected()
    }

    fun createRecord(slot: VaultDeviceSlot, dataKey: ByteArray): VaultDeviceRecord = checked {
        if (dataKey.size != 32) throw rejected()
        val owned = dataKey.copyOf()
        try {
            store.createUnused(slot)
            val key = store.existing(slot) ?: throw rejected()
            val record = VaultDeviceRecord.create(slot, VaultKeyWrap.wrap(key, slot.context, owned))
            // Re-read the backend and verify the encoded record before return.
            val opened = openRecord(slot, record.encode())
            try {
                if (!MessageDigest.isEqual(owned, opened)) throw rejected()
            } finally { opened.fill(0) }
            record
        } finally { owned.fill(0) }
    }

    fun openRecord(expected: VaultDeviceSlot, encoded: ByteArray): ByteArray = checked {
        val record = VaultDeviceRecord.decode(encoded) ?: throw rejected()
        if (record.slot != expected) throw rejected()
        val key = store.existing(expected) ?: throw rejected()
        VaultKeyWrap.unwrap(key, expected.context, record.envelope())
    }
}
