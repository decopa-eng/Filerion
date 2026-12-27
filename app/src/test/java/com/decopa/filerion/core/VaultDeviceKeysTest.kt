package com.decopa.filerion.core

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
        var unavailable = false
        override fun createUnused(slot: VaultDeviceSlot) {
            if (keys.containsKey(slot)) throw GeneralSecurityException("existing")
            creates++
            keys[slot] = SecretKeySpec(ByteArray(32) { creates.toByte() }, "AES")
        }
        override fun existing(slot: VaultDeviceSlot): SecretKey? {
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
        }
    }

    @Test fun lookupNeverProvisionsOrReplaces() {
        val store = Store()
        val keys = VaultDeviceKeys(store)
        val slot = VaultDeviceSlot(UUID.randomUUID(), 1, UUID.randomUUID())
        val data = ByteArray(32)
        rejected { keys.wrapExisting(slot, data) }
        rejected { keys.unwrapExisting(slot, ByteArray(61)) }
        assertEquals(0, store.creates)
        keys.provision(slot)
        val envelope = keys.wrapExisting(slot, data)
        rejected { keys.provision(slot) }
        store.unavailable = true
        rejected { keys.unwrapExisting(slot, envelope) }
        rejected { keys.wrapExisting(slot, data) }
        assertEquals(1, store.creates)
        store.unavailable = false
        val opened = keys.unwrapExisting(slot, envelope)
        try { assertArrayEquals(data, opened) } finally { opened.fill(0); data.fill(0) }
    }

    @Test fun separateRecoverySlotDoesNotDestroyOldKey() {
        val store = Store()
        val keys = VaultDeviceKeys(store)
        val old = VaultDeviceSlot(UUID.randomUUID(), 7, UUID.randomUUID())
        val replacement = old.copy(id = UUID.randomUUID())
        val data = ByteArray(32) { 19 }
        keys.provision(old)
        val envelope = keys.wrapExisting(old, data)
        keys.provision(replacement)
        assertNotEquals(old.alias, replacement.alias)
        rejected { keys.unwrapExisting(replacement, envelope) }
        val recovered = keys.unwrapExisting(old, envelope)
        try {
            val next = keys.wrapExisting(replacement, recovered)
            val result = keys.unwrapExisting(replacement, next)
            try { assertArrayEquals(data, result) } finally { result.fill(0) }
            val oldResult = keys.unwrapExisting(old, envelope)
            try { assertArrayEquals(data, oldResult) } finally { oldResult.fill(0) }
        } finally { recovered.fill(0); data.fill(0) }
        assertEquals(2, store.creates)
    }
}
