package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import org.junit.Assert.*
import org.junit.Test

class StagedCopyTest {
    private class Fixture(val data: ByteArray) {
        val stage = ByteArrayOutputStream()
        fun verify(limit: Long = 100, expected: Long? = null,
                   readback: () -> InputStream = { ByteArrayInputStream(stage.toByteArray()) },
                   cancelled: () -> Boolean = { false }) =
            StagedCopy.verify({ ByteArrayInputStream(data) }, { stage }, readback, limit, expected, cancelled)
    }
    private fun expectIo(action: () -> Unit): IOException {
        try { action() } catch (e: IOException) { return e }
        throw AssertionError("Expected IOException")
    }

    @Test fun verifiesKnownDigest() {
        val result = Fixture("abc".toByteArray()).verify(expected = 3)
        assertEquals(3L, result.bytes)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", result.sha256)
    }
    @Test fun emptyAtZeroBudget() {
        val result = Fixture(byteArrayOf()).verify(limit = 0, expected = 0)
        assertEquals(0L, result.bytes)
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", result.sha256)
    }
    @Test fun exactBudgetAcrossBuffers() {
        val data = ByteArray(131073) { it.toByte() }
        val fixture = Fixture(data)
        assertEquals(data.size.toLong(), fixture.verify(limit = data.size.toLong()).bytes)
        assertArrayEquals(data, fixture.stage.toByteArray())
    }
    @Test fun sourceShorterThanExpectedFails() {
        expectIo { Fixture(byteArrayOf(1)).verify(expected = 2) }
    }
    @Test fun oversizedDeclaredSizeDoesNotOpenStreams() {
        var opened = false
        expectIo {
            StagedCopy.verify({ opened = true; ByteArrayInputStream(byteArrayOf()) },
                { opened = true; ByteArrayOutputStream() }, { opened = true; ByteArrayInputStream(byteArrayOf()) }, 1, 2)
        }
        assertFalse(opened)
    }
    @Test fun sourceOverBudgetNeverWritesPastLimit() {
        val fixture = Fixture(ByteArray(9))
        expectIo { fixture.verify(limit = 8) }
        assertTrue(fixture.stage.size() <= 8)
    }
    @Test fun zeroProgressFailsInsteadOfSpinning() {
        val stalled = object : InputStream() {
            override fun read() = 0
            override fun read(b: ByteArray, off: Int, len: Int) = 0
        }
        expectIo { StagedCopy.verify({ stalled }, { ByteArrayOutputStream() },
            { error("Must not reopen") }, 10) }
    }
    @Test fun sameLengthCorruptionFails() {
        expectIo { Fixture(byteArrayOf(1, 2)).verify(readback = { ByteArrayInputStream(byteArrayOf(1, 3)) }) }
    }
    @Test fun truncatedReadbackFails() {
        expectIo { Fixture(byteArrayOf(1, 2)).verify(readback = { ByteArrayInputStream(byteArrayOf(1)) }) }
    }
    @Test fun extendedReadbackFails() {
        expectIo { Fixture(byteArrayOf(1)).verify(readback = { ByteArrayInputStream(byteArrayOf(1, 2)) }) }
    }
    @Test fun cancelledBeforeOpen() {
        var opened = false
        val failure = expectIo { StagedCopy.verify({ opened = true; ByteArrayInputStream(byteArrayOf()) },
            { ByteArrayOutputStream() }, { ByteArrayInputStream(byteArrayOf()) }, 1, cancelled = { true }) }
        assertTrue(failure is InterruptedIOException)
        assertFalse(opened)
    }
    @Test fun cancellationDuringReadbackCannotProduceEvidence() {
        var stopped = false
        val failure = expectIo { Fixture(byteArrayOf(1)).verify(
            readback = { stopped = true; ByteArrayInputStream(byteArrayOf(1)) }, cancelled = { stopped }) }
        assertTrue(failure is InterruptedIOException)
    }
    @Test fun ownedCopyAndRevalidationBuffersAreClearedOnSuccessAndFailure() {
        val bytes = byteArrayOf(11,22,33)
        lateinit var captured: ByteArray
        fun source(fail: Boolean = false): InputStream = object : ByteArrayInputStream(bytes) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                captured = b
                val n = super.read(b,off,len)
                if (fail && n > 0) throw IOException("Synthetic read failure")
                return n
            }
        }
        val stage = ByteArrayOutputStream()
        val evidence = StagedCopy.verify({ source() },{ stage },
            { ByteArrayInputStream(stage.toByteArray()) },3,3)
        assertTrue(captured.all { it == 0.toByte() })
        expectIo { StagedCopy.verify({ source(true) },{ ByteArrayOutputStream() },
            { error("Must not reopen") },3,3) }
        assertTrue(captured.all { it == 0.toByte() })
        assertEquals(evidence,StagedCopy.revalidate({ source() },evidence))
        assertTrue(captured.all { it == 0.toByte() })
        expectIo { StagedCopy.revalidate({ source(true) },evidence) }
        assertTrue(captured.all { it == 0.toByte() })
    }

    @Test fun writeFailureClosesSourceAndStageWithoutReopen() {
        var sourceClosed = false
        var stageClosed = false
        val source = object : ByteArrayInputStream(byteArrayOf(1)) {
            override fun close() { sourceClosed = true; super.close() }
        }
        val stage = object : OutputStream() {
            override fun write(b: Int) { throw IOException("synthetic failure") }
            override fun close() { stageClosed = true }
        }
        expectIo { StagedCopy.verify({ source }, { stage }, { error("Must not reopen") }, 2) }
        assertTrue(sourceClosed)
        assertTrue(stageClosed)
    }
}
