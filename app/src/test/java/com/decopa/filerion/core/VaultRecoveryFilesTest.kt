package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.UUID
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VaultRecoveryFilesTest {
    @get:Rule val temp = TemporaryFolder()
    private class Keys : VaultDeviceKeyStore {
        private val records = mutableMapOf<VaultDeviceSlot, SecretKey>()
        var creates = 0
        override fun createUnused(slot: VaultDeviceSlot) {
            check(!records.containsKey(slot))
            creates++
            records[slot] = SecretKeySpec(ByteArray(32) { creates.toByte() }, "AES")
        }
        override fun existing(slot: VaultDeviceSlot) = records[slot]
    }

    private class Target(private val path: java.nio.file.Path) : NewDocumentTarget {
        override var fingerprint = "a".repeat(64)
        var reads = 0
        override fun checkEmpty() {
            if (!Files.isRegularFile(path) || Files.size(path) != 0L) throw IOException("not empty")
        }
        override fun openOutput(): OutputStream = Files.newOutputStream(path)
        override fun openRead(): InputStream { reads++; return Files.newInputStream(path) }
        override fun checkAfter(expectedBytes: Long) {
            if (Files.size(path) != expectedBytes) throw IOException("wrong size")
        }
    }

    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected recovery file access") }
        catch (e: IOException) { assertEquals("Vault recovery file unavailable", e.message); assertNull(e.cause) }
    }

    @Test fun exportReadbackAndIndependentImportRestore() {
        val workspace = PrivateCopyStager(temp.newFolder().toPath())
        val targetPath = temp.newFile().toPath()
        val target = Target(targetPath)
        val expected = VaultRecoveryId(UUID.randomUUID(), 1, UUID.randomUUID())
        val data = ByteArray(32) { 17 }
        val operation = UUID.randomUUID()
        VaultRecoveryHandoff.create(expected, data).use { handoff ->
            val exported = VaultRecoveryFiles.export(handoff, workspace, operation, target)
            assertEquals(CopyPhase.COMMITTED, workspace.checkpoint(operation)?.progress?.phase)
            val ciphertext = Files.readAllBytes(targetPath)
            assertArrayEquals(handoff.encryptedRecord(), ciphertext)
            assertEquals(VaultRecovery.RECORD_BYTES, ciphertext.size)
            val code = handoff.reveal()
            try {
                val before = target.reads
                Files.write(targetPath, ciphertext.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() })
                assertFalse(exported.confirm(code.copyOf()))
                assertTrue(target.reads > before)
                Files.write(targetPath, ciphertext)
                target.fingerprint = "b".repeat(64)
                val rejected = code.copyOf()
                denied { exported.confirm(rejected) }
                assertTrue(rejected.all { it == '\u0000' })
                target.fingerprint = "a".repeat(64)
                assertTrue(exported.confirm(code.copyOf()))
                assertEquals(VaultRecoveryHandoff.State.CONFIRMED, handoff.state)
                val imported = VaultRecoveryFiles.readImport({ Files.newInputStream(targetPath) })
                assertEquals(expected, imported.identity)
                val backend = Keys()
                val keys = VaultDeviceKeys(backend)
                val destination = VaultDeviceSlot(expected.vault, expected.generation, UUID.randomUUID())
                val wrong = code.copyOf().also { it[0] = if (it[0] == 'A') 'B' else 'A' }
                denied { imported.restore(expected, wrong, destination, keys) }
                assertTrue(wrong.all { it == '\u0000' })
                denied { imported.restore(expected.copy(id = UUID.randomUUID()), code.copyOf(), destination, keys) }
                assertEquals(0, backend.creates)
                val record = imported.restore(expected, code.copyOf(), destination, keys)
                val opened = keys.openRecord(destination, record.encode())
                try { assertArrayEquals(data, opened) } finally { opened.fill(0) }
                denied { imported.restore(expected, code.copyOf(), destination, keys) }
                assertEquals(1, backend.creates)
            } finally { code.fill('\u0000'); data.fill(0) }
        }
    }

    @Test fun rejectsNonemptyTargetAndBoundedBadImport() {
        val workspace = PrivateCopyStager(temp.newFolder().toPath())
        val targetPath = temp.newFile().toPath()
        Files.write(targetPath, byteArrayOf(99))
        val expected = VaultRecoveryId(UUID.randomUUID(), 1, UUID.randomUUID())
        VaultRecoveryHandoff.create(expected, ByteArray(32)).use { handoff ->
            denied { VaultRecoveryFiles.export(handoff, workspace, UUID.randomUUID(), Target(targetPath)) }
            assertArrayEquals(byteArrayOf(99), Files.readAllBytes(targetPath))
            val record = handoff.encryptedRecord()
            for (bad in listOf(record.copyOf(record.size - 1), record + byteArrayOf(1),
                record.copyOf().also { it[0] = 0 })) {
                denied { VaultRecoveryFiles.readImport({ ByteArrayInputStream(bad) }) }
            }
            var closed = false
            var read = 0
            denied { VaultRecoveryFiles.readImport({
                object : ByteArrayInputStream(record + ByteArray(1024)) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int =
                        super.read(b, off, len).also { if (it > 0) read += it }
                    override fun close() { closed = true; super.close() }
                }
            }) }
            assertTrue(closed)
            assertEquals(VaultRecovery.RECORD_BYTES + 1, read)
            try {
                VaultRecoveryFiles.readImport({ error("Must not open") }, { true })
                fail("Expected cancellation")
            } catch (_: StagedCopy.Cancelled) { }
        }
    }
}
