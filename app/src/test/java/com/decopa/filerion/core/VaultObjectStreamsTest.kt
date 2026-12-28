package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class VaultObjectStreamsTest {
    /** Deliberately non-cryptographic in-memory test double. Tests orchestration
     * only. The separate Tink fixture is required for real AEAD verification. */
    private class FixtureCipher : VaultObjectCipher {
        var writeAad = ByteArray(0)
        var readAad = ByteArray(0)
        var failFinal = false
        var stopEarly = false
        override fun encrypting(sink: OutputStream, aad: ByteArray): OutputStream {
            writeAad = aad.copyOf()
            sink.write(42)
            return object : FilterOutputStream(sink) {
                override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
                override fun close() { out.flush(); out.close() }
            }
        }
        override fun decrypting(source: InputStream, aad: ByteArray): InputStream {
            readAad = aad.copyOf()
            if (source.read() != 42) throw IOException("fixture header")
            return object : FilterInputStream(source) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (stopEarly) return -1
                    val n = super.read(b, off, len)
                    if (n == -1 && failFinal) throw IOException("fixture final tag")
                    return n
                }
            }
        }
    }

    private class Stage : VaultEncryptedStage {
        private val output = ByteArrayOutputStream()
        var opens = 0
        var reads = 0
        var change: (ByteArray) -> ByteArray = { it }
        override fun openNewCiphertext(): OutputStream {
            check(opens++ == 0)
            return output
        }
        override fun reopenCiphertext(): InputStream {
            reads++
            return ByteArrayInputStream(change(output.toByteArray()))
        }
    }

    private fun context(size: Long) = VaultObjectContext(UUID.randomUUID(), 1, UUID.randomUUID(), 1, size)
    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected success") }
        catch (e: IOException) { assertEquals("Vault object unavailable", e.message); assertNull(e.cause) }
    }

    @Test fun completeReadbackAndBoundIdentity() {
        val data = ByteArray(131073) { it.toByte() }
        val ctx = context(data.size.toLong())
        val cipher = FixtureCipher()
        val stage = Stage()
        VaultObjectStreams.sealVerified(ctx, data.size.toLong()+1, cipher, stage,
            { ByteArrayInputStream(data) })
        assertEquals(1, stage.opens)
        assertEquals(1, stage.reads)
        assertArrayEquals(ctx.aad(), cipher.writeAad)
        assertArrayEquals(cipher.writeAad, cipher.readAad)
        assertFalse(ctx.aad().contentEquals(ctx.copy(revision = 2).aad()))
        assertFalse(ctx.aad().contentEquals(ctx.copy(generation = 2).aad()))
        assertFalse(ctx.aad().contentEquals(ctx.copy(objectId = UUID.randomUUID()).aad()))
        assertFalse(ctx.aad().contentEquals(ctx.copy(vault = UUID.randomUUID()).aad()))
        assertFalse(ctx.aad().contentEquals(ctx.copy(plaintextBytes = 0).aad()))
        // Empty streams still require authenticated EOF.
        VaultObjectStreams.sealVerified(context(0), 1, FixtureCipher(), Stage(),
            { ByteArrayInputStream(ByteArray(0)) })
        denied { VaultObjectStreams.sealVerified(context(0), 1,
            FixtureCipher().also { it.failFinal = true }, Stage(),
            { ByteArrayInputStream(ByteArray(0)) }) }
    }

    @Test fun deniesLengthBudgetChangedReadbackAndCancellation() {
        val ctx = context(3)
        val data = byteArrayOf(1, 2, 3)
        fun run(stage: Stage = Stage(), cipher: FixtureCipher = FixtureCipher(),
                size: Long = 4, bytes: ByteArray = data) =
            VaultObjectStreams.sealVerified(ctx, size, cipher, stage, { ByteArrayInputStream(bytes) })
        val short = Stage()
        denied { run(stage = short, bytes = data.copyOf(2)) }
        assertEquals(0, short.reads)
        denied { run(bytes = data + byteArrayOf(4)) }
        val noBudget = Stage()
        denied { run(stage = noBudget, size = 3) }
        assertEquals(0, noBudget.opens)
        denied { run(stage = Stage().also { it.change = { b -> b.copyOf().also { x -> x[1] = 9 } } }) }
        denied { run(stage = Stage().also { it.change = { b -> b + byteArrayOf(5) } }) }
        denied { run(cipher = FixtureCipher().also { it.failFinal = true }) }
        denied { VaultObjectStreams.sealVerified(context(0), 3,
            FixtureCipher().also { it.stopEarly = true },
            Stage().also { it.change = { b -> b + byteArrayOf(9) } },
            { ByteArrayInputStream(ByteArray(0)) }) }
        val cancelled = Stage()
        try {
            VaultObjectStreams.sealVerified(ctx, 4, FixtureCipher(), cancelled,
                { error("Must not open") }, { true })
            fail("Expected cancellation")
        } catch (_: StagedCopy.Cancelled) { }
        assertEquals(0, cancelled.opens)
    }
}
