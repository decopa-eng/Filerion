package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class TransferProgressTest {
    private fun runCopy(data: ByteArray, known: Long?, observe: (TransferProgress) -> Unit): StagedCopyEvidence {
        val output = ByteArrayOutputStream()
        return StagedCopy.verifyObserved({ ByteArrayInputStream(data) }, { output },
            { ByteArrayInputStream(output.toByteArray()) }, data.size.toLong(), known, observe, { false })
    }
    @Test fun exactCopyAndReadbackCounts() {
        val data = ByteArray(65537)
        val events = mutableListOf<TransferProgress>()
        assertEquals(data.size.toLong(), runCopy(data, data.size.toLong(), events::add).bytes)
        for (pass in TransferPass.entries) {
            val samples = events.filter { it.pass == pass }
            assertEquals(0L, samples.first().bytes)
            assertEquals(data.size.toLong(), samples.last().bytes)
            assertEquals(listOf(0L, 65536L, 65537L), samples.map { it.bytes })
        }
    }
    @Test fun unknownCopyTotalNotInvented() {
        val events = mutableListOf<TransferProgress>()
        runCopy(byteArrayOf(1, 2), null, events::add)
        assertTrue(events.filter { it.pass == TransferPass.COPY }.all { it.total == null && it.percent == null })
        assertEquals(2L, events.last().total)
    }
    @Test fun emptyFileDoesNotInventCompletion() {
        val events = mutableListOf<TransferProgress>()
        runCopy(byteArrayOf(), 0L, events::add)
        assertEquals(2, events.size)
        assertTrue(events.all { it.bytes == 0L && it.percent == 0 })
    }
    @Test fun samplerLimitsUpdatesAndShowsPassTransition() {
        var time = 100L
        val events = mutableListOf<TransferProgress>()
        val sampler = TransferSampler({ time }, events::add)
        sampler.accept(TransferProgress(TransferPass.COPY, 0, 1000))
        repeat(100) { sampler.accept(TransferProgress(TransferPass.COPY, it.toLong(), 1000)) }
        assertEquals(1, events.size)
        time += 250
        sampler.accept(TransferProgress(TransferPass.COPY, 500, 1000))
        sampler.accept(TransferProgress(TransferPass.READBACK, 0, 1000))
        assertEquals(3, events.size)
        assertEquals(50, events[1].percent)
    }
    @Test fun progressDoesNotCertifyCorruptReadback() {
        val events = mutableListOf<TransferProgress>()
        try {
            StagedCopy.verifyObserved({ ByteArrayInputStream(byteArrayOf(1)) }, { ByteArrayOutputStream() },
                { ByteArrayInputStream(byteArrayOf(2)) }, 1, 1, events::add, { false })
            fail("Expected digest mismatch")
        } catch (_: IOException) { }
        assertEquals(100, events.last().percent)
        assertEquals(TransferPass.READBACK, events.last().pass)
    }
    @Test fun cancellationStillStopsObservedCopy() {
        var cancelled = false
        val events = mutableListOf<TransferProgress>()
        try {
            StagedCopy.verifyObserved({ ByteArrayInputStream(ByteArray(65537)) }, { ByteArrayOutputStream() },
                { error("Must not reopen") }, 65537, 65537, {
                    events.add(it)
                    if (it.bytes > 0) cancelled = true
                }, { cancelled })
            fail("Expected cancellation")
        } catch (_: StagedCopy.Cancelled) { }
        assertTrue(events.all { it.pass == TransferPass.COPY })
        assertEquals(65536L, events.last().bytes)
    }
}
