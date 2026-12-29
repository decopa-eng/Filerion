package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class WaveHeaderPreviewTest {
    private fun fixture(junk: Boolean = false): ByteArray {
        val size = if (junk) 64 else 52
        val b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        fun tag(s: String) { b.put(s.toByteArray(Charsets.US_ASCII)) }
        tag("RIFF"); b.putInt(size-8); tag("WAVE")
        if (junk) { tag("JUNK"); b.putInt(3); b.putInt(0) }
        tag("fmt "); b.putInt(16); b.putShort(1); b.putShort(2)
        b.putInt(48000); b.putInt(192000); b.putShort(4); b.putShort(16)
        tag("data"); b.putInt(8)
        return b.array()
    }

    private fun denied(block: () -> Unit) {
        try { block(); fail("Invalid or cancelled WAVE inspection returned") }
        catch (_: IOException) { }
    }

    @Test fun canonicalPcmReadsOnlyBoundedPreDataAndRejectsUnsupportedHeaders() {
        for (junk in listOf(false,true)) {
            val bytes = fixture(junk)
            var consumed = 0
            var closed = false
            val value = WaveHeaderPreview.read({
                object : ByteArrayInputStream(bytes) {
                    override fun read(b: ByteArray,off: Int,len: Int): Int =
                        super.read(b,off,minOf(3,len)).also { if (it>0) consumed+=it }
                    override fun close() { closed=true; super.close() }
                }
            },bytes.size.toLong())
            assertTrue(closed)
            assertEquals(bytes.size-8,consumed)
            assertEquals(WaveHeaderPreview.Header(2,48000,16,4,8,bytes.size.toLong()),value)
            assertEquals(2L,value.declaredFrames)
            assertEquals(0L,value.declaredDurationMillis)
        }
        val bytes = fixture()
        fun read(b: ByteArray, size: Long? = b.size.toLong()) =
            WaveHeaderPreview.read({ ByteArrayInputStream(b) },size)
        assertEquals(8L,read(bytes.copyOf(44),null).dataBytes) // declared only, not observed audio
        denied { read(bytes,51) }
        denied { read(bytes.copyOf(43),null) }
        for ((offset,value) in listOf(0 to 0,8 to 0,12 to 0,16 to 18,20 to 3,
            22 to 0,24 to 0,29 to 0,32 to 3,34 to 12,36 to 0,40 to 7,40 to 12)) {
            denied { read(bytes.copyOf().also { it[offset] = value.toByte() }) }
        }
        val huge = fixture(true).also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(4,131072).putInt(16,65536)
        }
        denied { read(huge,null) }
        denied { WaveHeaderPreview.read({ error("Cancelled open") },null,{ true }) }
        var stopped=false
        var closed=false
        denied { WaveHeaderPreview.read({
            object : ByteArrayInputStream(bytes) {
                override fun read(b: ByteArray,off: Int,len: Int): Int {
                    stopped=true
                    return super.read(b,off,len)
                }
                override fun close() { closed=true }
            }
        },null,{ stopped }) }
        assertTrue(closed)
        denied { WaveHeaderPreview.read({
            object : InputStream() {
                override fun read() = 0
                override fun read(b: ByteArray,off: Int,len: Int) = 0
            }
        },null) }
        denied { WaveHeaderPreview.read({
            object : ByteArrayInputStream(bytes) {
                override fun close() { throw IOException("Synthetic close failure") }
            }
        },null) }
        val row=DirectoryEntry("id","a.WAV","application/octet-stream",52,null)
        val listing=DirectoryResult.Entries(listOf(row),true)
        assertTrue(WaveHeaderPreview.eligible(row,listing))
        assertFalse(WaveHeaderPreview.eligible(row.copy(),listing))
        val short=row.copy(sizeBytes=43)
        assertFalse(WaveHeaderPreview.eligible(short,DirectoryResult.Entries(listOf(short),true)))
    }
}
