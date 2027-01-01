package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class BinarySearchTest {
    private fun scan(bytes: ByteArray,pattern: String,expected: Long? = null) =
        BinarySearch.scan(pattern,expected,{ ByteArrayInputStream(bytes) },{ false })
    private fun denied(action: () -> Unit) {
        try { action(); fail("Expected binary search rejection") } catch (_: IOException) { }
    }

    @Test fun findsOverlapsAcrossChunksAndReportsOnlyObservedOffsets() {
        val bytes = ByteArray(16388)
        for (i in 16382..16385) bytes[i] = 0xaa.toByte()
        val result = scan(bytes,"aA AA",bytes.size.toLong())
        assertEquals(BinarySearch.Result(bytes.size,3,listOf(16382,16383,16384),false),result)
        val cap = BinarySearch.MAX_BYTES
        val clipped = ByteArray(cap+1)
        clipped[cap-1] = 1
        clipped[cap] = 2
        assertEquals(BinarySearch.Result(cap,0,emptyList(),true),scan(clipped,"0102"))
        val many = scan(ByteArray(200),"00")
        assertEquals(200,many.count)
        assertEquals((0 until 128).toList(),many.offsets)
        assertFalse(many.partial)
        assertFalse(scan(ByteArray(cap),"FF",cap.toLong()).partial)
        assertEquals(BinarySearch.Result(0,0,emptyList(),false),scan(byteArrayOf(),"00",0))
    }

    @Test fun rejectsInvalidPatternsLengthProgressAndCancellation() {
        for (bad in listOf("","A","A A","GG","00\t01","00".repeat(33)," ".repeat(257))) {
            assertFalse(BinarySearch.validPattern(bad))
            denied { BinarySearch.scan(bad,null,{ error("Invalid pattern opened") },{ false }) }
        }
        for (wrong in listOf(-1L,0L,2L,Long.MAX_VALUE))
            denied { scan(byteArrayOf(1),"01",wrong) }
        denied { BinarySearch.scan("01",1,{ error("Cancelled read opened") },{ true }) }
        var stopped = false
        var closed = false
        denied {
            BinarySearch.scan("01",null,{
                object : ByteArrayInputStream(byteArrayOf(1)) {
                    override fun read(b: ByteArray,off: Int,len: Int): Int {
                        stopped = true
                        return super.read(b,off,len)
                    }
                    override fun close() { closed = true }
                }
            },{ stopped })
        }
        assertTrue(closed)
        denied {
            BinarySearch.scan("01",null,{
                object : InputStream() {
                    override fun read() = 0
                    override fun read(b: ByteArray,off: Int,len: Int) = 0
                }
            },{ false })
        }
        denied {
            BinarySearch.scan("01",1,{
                object : ByteArrayInputStream(byteArrayOf(1)) {
                    override fun close() { throw IOException("Synthetic close error") }
                }
            },{ false })
        }
    }
}
