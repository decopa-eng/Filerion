package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class DocumentComparisonTest {
    @Test fun observedBytesRatherThanDeclaredMetadataDetermineResult() {
        fun compare(a: ByteArray,b: ByteArray) = DocumentComparison.compare(
            { ByteArrayInputStream(a) },{ ByteArrayInputStream(b) })
        assertEquals(DocumentComparison.Result(0,0,true),compare(byteArrayOf(),byteArrayOf()))
        val a = ByteArray(65537) { it.toByte() }
        assertEquals(DocumentComparison.Result(65537,65537,true),compare(a,a.copyOf()))
        val b = a.copyOf().also { it[it.lastIndex] = 12 }
        assertEquals(DocumentComparison.Result(65537,65537,false),compare(a,b))
        assertEquals(DocumentComparison.Result(65537,1,false),compare(a,byteArrayOf(1)))
    }

    @Test fun boundedReadAndCancellationNeverReturnPartialComparison() {
        fun denied(block: () -> Unit) {
            try { block(); fail("Unexpected comparison") } catch (_: IOException) { }
        }
        var remaining = DocumentComparison.MAX_BYTES+1
        var closed = false
        var secondOpened = false
        denied {
            DocumentComparison.compare({
                object : InputStream() {
                    override fun read(): Int = if (remaining-- > 0) 0 else -1
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (remaining <= 0) return -1
                        val n = minOf(remaining,len.toLong()).toInt()
                        b.fill(0,off,off+n)
                        remaining -= n
                        return n
                    }
                    override fun close() { closed = true }
                }
            },{ secondOpened = true; ByteArrayInputStream(byteArrayOf()) })
        }
        assertTrue(closed)
        assertFalse(secondOpened)
        var cancelled = false
        denied {
            DocumentComparison.compare({
                object : ByteArrayInputStream(byteArrayOf(1)) {
                    override fun close() { cancelled = true; super.close() }
                }
            },{ secondOpened = true; ByteArrayInputStream(byteArrayOf()) },{ cancelled })
        }
        assertFalse(secondOpened)
        denied {
            DocumentComparison.compare({ ByteArrayInputStream(byteArrayOf(1)) },{
                object : ByteArrayInputStream(byteArrayOf(1)) {
                    override fun close() { throw IOException("Synthetic close failure") }
                }
            })
        }
    }
}
