package com.decopa.filerion.core

import java.security.GeneralSecurityException
import java.util.UUID
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Test

class VaultRecoveryTest {
    private class Store : VaultDeviceKeyStore {
        private val keys = mutableMapOf<VaultDeviceSlot, SecretKey>()
        var creates = 0
        override fun createUnused(slot: VaultDeviceSlot) {
            check(!keys.containsKey(slot))
            creates++
            keys[slot] = SecretKeySpec(ByteArray(32) { creates.toByte() }, "AES")
        }
        override fun existing(slot: VaultDeviceSlot): SecretKey? = keys[slot]
    }

    private fun rejected(action: () -> Unit) {
        try { action(); fail("Unexpected recovery access") }
        catch (e: GeneralSecurityException) {
            assertEquals("Vault recovery unavailable", e.message)
            assertNull(e.cause)
        }
    }

    @Test fun recoveryWithoutOriginalDeviceAndNoReplacement() {
        val old = VaultDeviceKeys(Store())
        val backend = Store()
        val replacement = VaultDeviceKeys(backend)
        val expected = VaultRecoveryId(UUID.randomUUID(), 2, UUID.randomUUID())
        val first = VaultDeviceSlot(expected.vault, expected.generation, UUID.randomUUID())
        val next = first.copy(id = UUID.randomUUID())
        val data = ByteArray(32) { 37 }
        val original = old.createRecord(first, data)
        val owned = old.openRecord(first, original.encode())
        val material = try { VaultRecovery.create(expected, owned) } finally { owned.fill(0) }
        material.use {
            val encoded = it.record()
            it.record().fill(0)
            assertArrayEquals(encoded, it.record())
            val secret = it.takeSecret()
            try {
                assertEquals(32, secret.size)
                assertEquals(VaultRecovery.RECORD_BYTES, encoded.size)
                rejected { it.takeSecret() }
                val restored = VaultRecovery.restoreToDevice(expected, encoded, secret, next, replacement)
                val opened = replacement.openRecord(next, restored.encode())
                try { assertArrayEquals(data, opened) } finally { opened.fill(0) }
                rejected { VaultRecovery.restoreToDevice(expected, encoded, secret, next, replacement) }
                assertEquals(1, backend.creates)
                // Authentic historical bytes can still be opened: not rollback protection.
                val replay = VaultRecovery.open(expected, encoded, secret)
                try { assertArrayEquals(data, replay) } finally { replay.fill(0) }
            } finally { secret.fill(0); data.fill(0) }
        }
    }

    @Test fun rejectMalformedWrongSecretAndScopeBeforeProvisioning() {
        val backend = Store()
        val keys = VaultDeviceKeys(backend)
        val expected = VaultRecoveryId(UUID.randomUUID(), 1, UUID.randomUUID())
        val next = VaultDeviceSlot(expected.vault, expected.generation, UUID.randomUUID())
        val data = ByteArray(32)
        VaultRecovery.create(expected, data).use { material ->
            val encoded = material.record()
            val secret = material.takeSecret()
            try {
                val wrong = secret.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
                try {
                    rejected { VaultRecovery.restoreToDevice(expected, encoded, wrong, next, keys) }
                } finally { wrong.fill(0) }
                rejected { VaultRecovery.open(expected, encoded, secret.copyOf(31)) }
                rejected { VaultRecovery.restoreToDevice(expected, encoded, secret, next.copy(generation = 2), keys) }
                rejected { VaultRecovery.restoreToDevice(expected, encoded, secret, next.copy(vault = UUID.randomUUID()), keys) }
                for (candidate in listOf(encoded.copyOf(encoded.size + 1), encoded.copyOf(encoded.size - 1))) {
                    rejected { VaultRecovery.restoreToDevice(expected, candidate, secret, next, keys) }
                }
                for (position in listOf(0, 4, 5, 21, 29, 45, encoded.lastIndex)) {
                    val changed = encoded.copyOf().also { it[position] = (it[position].toInt() xor 1).toByte() }
                    rejected { VaultRecovery.restoreToDevice(expected, changed, secret, next, keys) }
                }
                // Rewriting visible identity and approving that rewritten identity
                // still cannot move the ciphertext to a different recovery context.
                val changed = encoded.copyOf().also { it[29] = (it[29].toInt() xor 1).toByte() }
                val moved = expected.copy(id = UUID(expected.id.mostSignificantBits xor (1L shl 56),
                    expected.id.leastSignificantBits))
                rejected { VaultRecovery.restoreToDevice(moved, changed, secret, next, keys) }
                assertEquals(0, backend.creates)
            } finally { secret.fill(0); data.fill(0) }
        }
        val abandoned = VaultRecovery.create(expected, ByteArray(32))
        abandoned.close()
        rejected { abandoned.takeSecret() }
    }
}
