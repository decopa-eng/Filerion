package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class TransferRateTest {
    private fun p(bytes: Long, pass: TransferPass = TransferPass.COPY) =
        TransferProgress(pass, bytes, null)

    @Test fun firstSampleHasNoRateAndNextUsesActualInterval() {
        val rate = TransferRate()
        assertNull(rate.observe(p(100), 1000).bytesPerSecond)
        assertEquals(2000L, rate.observe(p(600), 1250).bytesPerSecond)
        assertEquals(500L, rate.observe(p(1100), 2250).bytesPerSecond)
    }

    @Test fun passChangeResetsRate() {
        val rate = TransferRate()
        rate.observe(p(0), 0)
        rate.observe(p(1000), 500)
        assertNull(rate.observe(p(0, TransferPass.READBACK), 501).bytesPerSecond)
        assertEquals(1000L, rate.observe(p(500, TransferPass.READBACK), 1001).bytesPerSecond)
    }

    @Test fun shortOrNonMonotonicTimeAndCountsDoNotInventRate() {
        val rate = TransferRate()
        rate.observe(p(0), 100)
        assertNull(rate.observe(p(1), 100).bytesPerSecond)
        assertNull(rate.observe(p(2), 99).bytesPerSecond)
        assertNull(rate.observe(p(3), 100).bytesPerSecond)
        assertNull(rate.observe(p(1), 500).bytesPerSecond)
        assertEquals(0L, rate.observe(p(1), 1000).bytesPerSecond)
    }

    @Test fun hugeRateIsNotWrapped() {
        val rate = TransferRate()
        rate.observe(p(0), 0)
        assertNull(rate.observe(p(Long.MAX_VALUE), 250).bytesPerSecond)
    }

    @Test fun hexEncodingMatchesIndependentReference() {
        val data = ByteArray(65537) { (it and 255).toByte() }
        val output = ByteArrayOutputStream()
        val expected = MessageDigest.getInstance("SHA-256").digest(data)
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        val actual = StagedCopy.verify({ ByteArrayInputStream(data) }, { output },
            { ByteArrayInputStream(output.toByteArray()) }, data.size.toLong())
        assertEquals(expected, actual.sha256)
        assertEquals(64, actual.sha256.length)
        assertArrayEquals(data, output.toByteArray())
    }
}
