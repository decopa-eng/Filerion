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

    private fun emptyCipher(): VaultObjectCipher = object : VaultObjectCipher {
        override fun encrypting(sink: OutputStream, aad: ByteArray): OutputStream =
            error("Empty snapshot must not encrypt objects")
        override fun decrypting(source: InputStream, aad: ByteArray): InputStream =
            error("Empty snapshot must not decrypt objects")
    }

    @Test fun newVaultRequiresIndependentRecoveryConfirmationAndFreshStorage() {
        val backend = Keys()
        val recordRoot = temp.root.toPath().resolve("new-vault-records")
        val records = VaultDeviceRecordStore(recordRoot,VaultDeviceKeys(backend))
        val root = temp.root.toPath().resolve("new-vault")
        val store = VaultObjectStore(root,4096,16)
        val workspace = PrivateCopyStager(temp.newFolder().toPath())
        VaultCreation.prepare().use { ceremony ->
            try { ceremony.reveal(); fail("Cannot reveal before export") }
            catch (e: IOException) { assertEquals("Vault creation unavailable",e.message) }
            val path = temp.newFile().toPath()
            val target = Target(path)
            ceremony.exportRecovery(workspace,UUID.randomUUID(),target)
            val shown = ceremony.reveal()
            val entered = shown.copyOf()
            shown.fill('\u0000')
            val record = Files.readAllBytes(path)
            assertEquals(0,backend.creates)
            assertFalse(Files.exists(root))
            assertFalse(Files.exists(recordRoot))
            val before = target.reads
            val binding = ceremony.finish(entered,store,records,{ emptyCipher() })
            assertEquals(ceremony.binding,binding)
            assertTrue(entered.all { it=='\u0000' })
            assertTrue(target.reads>before)
            assertEquals(1,backend.creates)
            assertTrue(store.openBoundSnapshot(binding,records,{ emptyCipher() },0).isEmpty())
            assertArrayEquals(record,Files.readAllBytes(path))
            try {
                ceremony.finish(CharArray(71),store,records,{ error("Cannot retry") })
                fail("Cannot reuse creation")
            } catch (e: IOException) { assertEquals("Vault creation unavailable",e.message) }
            assertEquals(1,backend.creates)
        }
    }

    @Test fun wrongRecoveryAndExistingStoreNeverCreateDeviceKey() {
        val backend=Keys()
        val records=VaultDeviceRecordStore(temp.root.toPath().resolve("denied-records"),VaultDeviceKeys(backend))
        val workspace=PrivateCopyStager(temp.newFolder().toPath())
        for (mode in listOf("wrong","changed","existing")) {
            val root=temp.root.toPath().resolve("denied-"+mode)
            VaultCreation.prepare().use { ceremony ->
                val path=temp.newFile().toPath()
                ceremony.exportRecovery(workspace,UUID.randomUUID(),Target(path))
                val code=ceremony.reveal()
                if (mode=="wrong") code[0]=if (code[0]=='A') 'B' else 'A'
                if (mode=="changed") Files.write(path,Files.readAllBytes(path).also {
                    it[it.lastIndex]=(it.last().toInt() xor 1).toByte()
                })
                if (mode=="existing") {
                    Files.createDirectory(root)
                    Files.write(root.resolve("preserved"),byteArrayOf(9))
                }
                try {
                    ceremony.finish(code,VaultObjectStore(root,4096,16),records,
                        { error("Must not construct cipher") })
                    fail("Unexpected creation")
                } catch (e: IOException) { assertEquals("Vault creation unavailable",e.message) }
                assertTrue(code.all { it=='\u0000' })
                assertEquals(0,backend.creates)
                assertEquals(mode=="existing",Files.exists(root))
                if (mode=="existing") assertArrayEquals(byteArrayOf(9),Files.readAllBytes(root.resolve("preserved")))
            }
        }
        assertFalse(Files.exists(temp.root.toPath().resolve("denied-records")))
    }
}
