package com.decopa.filerion.core

import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VaultDeviceRecordStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private class Keys : VaultDeviceKeyStore {
        private val entries = mutableMapOf<VaultDeviceSlot, SecretKey>()
        var unavailable = false
        var lookups = 0
        var failAt = -1
        var onCreate: () -> Unit = {}
        var onLookup: () -> Unit = {}
        override fun createUnused(slot: VaultDeviceSlot) {
            check(!entries.containsKey(slot))
            entries[slot] = SecretKeySpec(ByteArray(32) { (entries.size + 1).toByte() }, "AES")
            onCreate()
        }
        override fun existing(slot: VaultDeviceSlot): SecretKey? {
            lookups++
            onLookup()
            if (unavailable || lookups == failAt) throw IOException("private detail")
            return entries[slot]
        }
    }

    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected record access") }
        catch (e: IOException) {
            assertEquals("Vault record unavailable", e.message)
            assertNull(e.cause)
        }
    }

    @Test fun exclusivePublicationAndBoundedRead() {
        val directory = temp.root.toPath().resolve("vault")
        val backend = Keys()
        val keys = VaultDeviceKeys(backend)
        val store = VaultDeviceRecordStore(directory, keys)
        val slot = VaultDeviceSlot(UUID.randomUUID(), 1, UUID.randomUUID())
        val data = ByteArray(32) { 12 }
        denied { store.open(slot) }
        assertFalse(Files.exists(directory))
        val record = keys.createRecord(slot, data)
        store.publish(slot, record)
        val target = directory.resolve("${slot.vault}.${slot.generation}.${slot.id}.record")
        val published = Files.readAllBytes(target)
        denied { store.publish(slot, record) }
        assertArrayEquals(record.encode(), published)
        assertArrayEquals(published, Files.readAllBytes(target))
        val reopened = VaultDeviceRecordStore(directory, keys).open(slot)
        try { assertArrayEquals(data, reopened) } finally { reopened.fill(0) }
        Files.write(target, published + byteArrayOf(1))
        denied { store.open(slot) }
        Files.write(target, published.copyOf(published.size - 1))
        denied { store.open(slot) }
        Files.write(target, published.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() })
        denied { store.open(slot) }
        data.fill(0)
    }

    @Test fun interruptedAndUncertainPublicationPreservesEvidence() {
        val directory = temp.newFolder().toPath()
        val backend = Keys()
        val keys = VaultDeviceKeys(backend)
        val store = VaultDeviceRecordStore(directory, keys)
        val slot = VaultDeviceSlot(UUID.randomUUID(), 1, UUID.randomUUID())
        val data = ByteArray(32) { 4 }
        val record = keys.createRecord(slot, data)
        val stem = "${slot.vault}.${slot.generation}.${slot.id}"
        val pending = directory.resolve(stem + ".pending")
        val target = directory.resolve(stem + ".record")
        Files.write(pending, record.encode())
        denied { store.open(slot) }
        denied { store.publish(slot, record) }
        assertFalse(Files.exists(target))
        assertArrayEquals(record.encode(), Files.readAllBytes(pending))
        // Synthetic interrupted-stage fixture reset only, not production cleanup.
        Files.delete(pending)
        Files.createSymbolicLink(target, pending)
        denied { store.publish(slot, record) }
        assertTrue(Files.isSymbolicLink(target))
        Files.delete(target)
        backend.failAt = backend.lookups + 2 // authenticate after link
        denied { store.publish(slot, record) }
        assertTrue(Files.isSameFile(target, pending))
        assertArrayEquals(record.encode(), Files.readAllBytes(target))
        // Explicit final-name reopen can authenticate after access is restored.
        val result = store.open(slot)
        try { assertArrayEquals(data, result) } finally { result.fill(0); data.fill(0) }
        denied { store.publish(slot, record) }
        assertTrue(Files.exists(pending))
    }
    @Test fun cancellationAtKeyCreationAndPublicationBoundariesPreservesEvidence() {
        val directory = temp.newFolder().toPath()
        val backend = Keys()
        val keys = VaultDeviceKeys(backend)
        val store = VaultDeviceRecordStore(directory,keys)
        val data = ByteArray(32) { 17 }
        fun slot() = VaultDeviceSlot(UUID.randomUUID(),1,UUID.randomUUID())
        fun name(s: VaultDeviceSlot,suffix: String) =
            directory.resolve("${s.vault}.${s.generation}.${s.id}.$suffix")
        fun cancelled(action: () -> Unit) {
            try { action(); fail("Cancelled operation delivered success") }
            catch (_: StagedCopy.Cancelled) {}
        }
        try {
            val a = slot()
            var stop = false
            backend.onCreate = { stop = true }
            cancelled { store.provision(a,data) { stop } }
            assertEquals(0,backend.lookups)
            assertFalse(Files.exists(name(a,"record")))
            assertFalse(Files.exists(name(a,"pending")))
            stop = false
            backend.onCreate = {}
            denied { store.provision(a,data) } // existing alias is never reused

            val b = slot()
            val record = keys.createRecord(b,data)
            cancelled {
                store.publish(b,record) { Files.exists(name(b,"pending")) }
            }
            assertTrue(Files.exists(name(b,"pending")))
            assertFalse(Files.exists(name(b,"record")))
            denied { store.publish(b,record) }

            val c = slot()
            val other = keys.createRecord(c,data)
            backend.onLookup = { if (Files.exists(name(c,"record"))) stop = true }
            cancelled { store.publish(c,other) { stop } }
            assertTrue(Files.isSameFile(name(c,"record"),name(c,"pending")))
            assertArrayEquals(other.encode(),Files.readAllBytes(name(c,"record")))
            stop = false
            backend.onLookup = {}
            val reopened = store.open(c)
            try { assertArrayEquals(data,reopened) } finally { reopened.fill(0) }
            denied { store.publish(c,other) }
        } finally { data.fill(0) }
    }

}
