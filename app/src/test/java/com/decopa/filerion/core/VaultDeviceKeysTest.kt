package com.decopa.filerion.core

import java.io.IOException
import java.security.GeneralSecurityException
import java.util.UUID
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Test

class VaultDeviceKeysTest {
    private class Store : VaultDeviceKeyStore {
        val keys = mutableMapOf<VaultDeviceSlot, SecretKey>()
        var creates = 0
        var lookups = 0
        var unavailable = false
        var failLookup = -1
        override fun createUnused(slot: VaultDeviceSlot) {
            if (keys.containsKey(slot)) throw GeneralSecurityException("existing")
            creates++
            keys[slot] = SecretKeySpec(ByteArray(32) { creates.toByte() }, "AES")
        }
        override fun existing(slot: VaultDeviceSlot): SecretKey? {
            lookups++
            if (lookups == failLookup) throw IOException("private provider detail")
            if (unavailable) throw GeneralSecurityException("invalidated")
            return keys[slot]
        }
    }
    private fun rejected(action: () -> Unit) {
        try {
            action()
            fail("Unexpected key access")
        } catch (e: GeneralSecurityException) {
            assertEquals("Vault device key unavailable", e.message)
            assertNull(e.cause)
        }
    }

    @Test fun lookupNeverProvisionsOrReplaces() {
        val store = Store()
        val keys = VaultDeviceKeys(store)
        val slot = VaultDeviceSlot(UUID.randomUUID(), 1, UUID.randomUUID())
        val data = ByteArray(32)
        rejected { keys.openRecord(slot, ByteArray(VaultDeviceRecord.SIZE)) }
        rejected { keys.createRecord(slot, ByteArray(31)) }
        assertEquals(0, store.creates)
        val encoded = keys.createRecord(slot, data).encode()
        rejected { keys.createRecord(slot, data) }
        store.unavailable = true
        rejected { keys.openRecord(slot, encoded) }
        assertEquals(1, store.creates)
        store.unavailable = false
        val opened = keys.openRecord(slot, encoded)
        try { assertArrayEquals(data, opened) } finally { opened.fill(0); data.fill(0) }
    }

    @Test fun separateRecoverySlotDoesNotDestroyOldKey() {
        val store = Store()
        val keys = VaultDeviceKeys(store)
        val old = VaultDeviceSlot(UUID.randomUUID(), 7, UUID.randomUUID())
        val replacement = old.copy(id = UUID.randomUUID())
        val data = ByteArray(32) { 19 }
        val envelope = keys.createRecord(old, data).encode()
        assertNotEquals(old.alias, replacement.alias)
        rejected { keys.openRecord(replacement, envelope) }
        val recovered = keys.openRecord(old, envelope)
        try {
            val next = keys.createRecord(replacement, recovered).encode()
            val result = keys.openRecord(replacement, next)
            try { assertArrayEquals(data, result) } finally { result.fill(0) }
            val oldResult = keys.openRecord(old, envelope)
            try { assertArrayEquals(data, oldResult) } finally { oldResult.fill(0) }
        } finally { recovered.fill(0); data.fill(0) }
        assertEquals(2, store.creates)
    }

    @Test fun recordIdentityAndReadbackFailureAreFailClosed() {
        val store = Store()
        val keys = VaultDeviceKeys(store)
        val slot = VaultDeviceSlot(UUID.randomUUID(), 1, UUID.randomUUID())
        val data = ByteArray(32) { 5 }
        val record = keys.createRecord(slot, data)
        val encoded = record.encode()
        assertEquals(106, encoded.size)
        val parsed = requireNotNull(VaultDeviceRecord.decode(encoded))
        assertEquals(slot, parsed.slot)
        assertArrayEquals(encoded, parsed.encode())
        val copy = parsed.envelope()
        copy.fill(0)
        assertArrayEquals(encoded, parsed.encode())
        val lookups = store.lookups
        rejected { keys.openRecord(slot, encoded.copyOf(encoded.size + 1)) }
        rejected { keys.openRecord(slot, encoded.copyOf(encoded.size - 1)) }
        rejected { keys.openRecord(slot.copy(id = UUID.randomUUID()), encoded) }
        assertEquals(lookups, store.lookups)
        // Even if a faulty backend aliases the same key under a different slot,
        // authenticated slot context rejects transplanted ciphertext.
        val other = slot.copy(id = UUID.randomUUID())
        store.keys[other] = requireNotNull(store.keys[slot])
        val forged = VaultDeviceRecord.create(other, parsed.envelope()).encode()
        rejected { keys.openRecord(other, forged) }
        val damaged = encoded.copyOf()
        damaged[damaged.lastIndex] = (damaged.last().toInt() xor 1).toByte()
        rejected { keys.openRecord(slot, damaged) }
        val fresh = slot.copy(id = UUID.randomUUID())
        store.failLookup = store.lookups + 2
        rejected { keys.createRecord(fresh, data) }
        assertTrue(store.keys.containsKey(fresh))
        rejected { keys.createRecord(fresh, data) }
        assertEquals(2, store.creates)
        data.fill(0)
    }
}
