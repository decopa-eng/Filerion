package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.security.SecureRandom
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Integration with the real candidate library; private synthetic file only. */
class TinkVaultObjectCipherCandidateTest {
    @get:Rule val temp = TemporaryFolder()

    private class DiskStage(private val path: Path,
                            private val beforeRead: () -> Unit = {}) : VaultEncryptedStage {
        var writes = 0
        var reads = 0
        override fun openNewCiphertext(): OutputStream {
            val out = Files.newOutputStream(path, CREATE_NEW, WRITE, NOFOLLOW_LINKS)
            writes++
            return out
        }
        override fun reopenCiphertext(): InputStream {
            reads++
            beforeRead()
            check(Files.isRegularFile(path, NOFOLLOW_LINKS))
            return Files.newInputStream(path, NOFOLLOW_LINKS)
        }
    }

    private fun ctx(size: Int) = VaultObjectContext(UUID.randomUUID(), 1, UUID.randomUUID(), 1, size.toLong())
    private fun key() = ByteArray(32).also { SecureRandom().nextBytes(it) }
    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected vault success") }
        catch (e: IOException) { assertEquals("Vault object unavailable", e.message) }
    }

    @Test fun actualCipherAndCoreRoundTripOnDisk() {
        val key = key()
        try {
            val writer = TinkVaultObjectCipherCandidate.fromDataKey(key)
            val reader = TinkVaultObjectCipherCandidate.fromDataKey(key)
            for (size in listOf(0, 4096, 131073)) {
                val context = ctx(size)
                val data = ByteArray(size) { (it xor (it ushr 9)).toByte() }
                val path = temp.root.toPath().resolve("sealed-$size")
                val stage = DiskStage(path)
                VaultObjectStreams.sealVerified(context, size.toLong()+8192, writer, stage,
                    { ByteArrayInputStream(data) })
                assertEquals(1, stage.writes)
                assertEquals(1, stage.reads)
                assertTrue(Files.size(path) > size)
                val opened = Files.newInputStream(path).use { raw ->
                    reader.decrypting(raw, context.aad()).use { it.readBytes() }
                }
                try { assertArrayEquals(data, opened) }
                finally { opened.fill(0); data.fill(0) }
                denied { VaultObjectStreams.sealVerified(context, size.toLong()+8192,
                    writer, stage, { ByteArrayInputStream(ByteArray(size)) }) }
                assertEquals(1, stage.writes)
            }
        } finally { key.fill(0) }
    }

    @Test fun actualTamperAndWrongReadContextFailClosed() {
        val key = key()
        val wrong = key()
        try {
            val cipher = TinkVaultObjectCipherCandidate.fromDataKey(key)
            val wrongCipher = TinkVaultObjectCipherCandidate.fromDataKey(wrong)
            val context = ctx(8193)
            fun run(name: String, reader: VaultObjectCipher = cipher,
                    change: (Path) -> Unit = {}, readContext: ByteArray? = null) {
                val path = temp.root.toPath().resolve(name)
                val bridge = object : VaultObjectCipher {
                    override fun encrypting(sink: OutputStream, aad: ByteArray) =
                        cipher.encrypting(sink, aad)
                    override fun decrypting(source: InputStream, aad: ByteArray) =
                        reader.decrypting(source, readContext ?: aad)
                }
                val stage = DiskStage(path) { change(path) }
                denied { VaultObjectStreams.sealVerified(context, 16384, bridge, stage,
                    { ByteArrayInputStream(ByteArray(8193)) }) }
                assertEquals(1, stage.writes)
                assertEquals(1, stage.reads)
                assertTrue(Files.exists(path)) // never delete uncertain staging
            }
            run("wrong-key", wrongCipher)
            run("wrong-context", readContext = context.copy(revision = 2).aad())
            run("truncated", change = { path ->
                RandomAccessFile(path.toFile(), "rw").use { it.setLength(it.length()-1) }
            })
            run("changed", change = { path ->
                RandomAccessFile(path.toFile(), "rw").use {
                    it.seek(4096); val b = it.read(); it.seek(4096); it.write(b xor 1)
                }
            })
        } finally { key.fill(0); wrong.fill(0) }
    }

    @Test fun actualCiphertextBudgetAndCancellationNeverAcceptPartialStage() {
        val key = key()
        try {
            val cipher = TinkVaultObjectCipherCandidate.fromDataKey(key)
            val context = ctx(8193)
            val path = temp.root.toPath().resolve("bounded")
            val stage = DiskStage(path)
            denied { VaultObjectStreams.sealVerified(context, 8194, cipher, stage,
                { ByteArrayInputStream(ByteArray(8193)) }) }
            assertTrue(Files.size(path) <= 8194)
            assertEquals(0, stage.reads)
            val cancelled = DiskStage(temp.root.toPath().resolve("cancelled"))
            try {
                VaultObjectStreams.sealVerified(context, 16384, cipher, cancelled,
                    { error("Must not open") }, { true })
                fail("Expected cancellation")
            } catch (_: StagedCopy.Cancelled) { }
            assertEquals(0, cancelled.writes)
        } finally { key.fill(0) }
    }
}
