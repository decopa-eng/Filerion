package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class FlacStreamInfoPreviewTest {
    private fun fixture(rate: Int = 96000, channels: Int = 6, bits: Int = 24,
                        samples: Long = 0x123456789L, last: Boolean = true): ByteArray {
        // Leave room for the declared maximum frame. Tail is synthetic and never read.
        val b = ByteBuffer.allocate(42+4096+(if (last) 0 else 4))
        b.put("fLaC".toByteArray(Charsets.US_ASCII))
        b.put(if (last) 0x80.toByte() else 0.toByte())
        b.put(byteArrayOf(0,0,34))
        b.putShort(16); b.putShort(4096)
        b.put(byteArrayOf(0,0,32,0,16,0))
        b.putLong((rate.toLong() shl 44) or ((channels-1).toLong() shl 41) or
            ((bits-1).toLong() shl 36) or samples)
        return b.array()
    }
    private fun denied(action: () -> Unit) {
        try { action(); fail("Invalid or cancelled FLAC prefix returned") }
        catch (_: IOException) { }
    }

    @Test fun streamInfoDeclaresUnsignedFieldsWithoutReadingFrames() {
        val bytes = fixture()
        var consumed=0
        var closed=false
        val h = FlacStreamInfoPreview.read({
            object : ByteArrayInputStream(bytes) {
                override fun read(b: ByteArray,off: Int,len: Int): Int =
                    super.read(b,off,minOf(5,len)).also { if (it>0) consumed+=it }
                override fun close() { closed=true; super.close() }
            }
        },bytes.size.toLong())
        assertTrue(closed)
        assertEquals(42,consumed)
        assertEquals(FlacStreamInfoPreview.Header(96000,6,24,0x123456789L,16,4096,32,4096,true),h)
        assertEquals(0x123456789L*1000/96000,h.declaredDurationMillis)
        fun read(b: ByteArray, size: Long? = b.size.toLong()) =
            FlacStreamInfoPreview.read({ ByteArrayInputStream(b) },size)
        val unknown = fixture(samples=0,last=false).also { it.fill(0,12,18) }
        assertEquals(FlacStreamInfoPreview.Header(96000,6,24,null,16,4096,null,null,false),read(unknown))
        assertNull(read(unknown).declaredDurationMillis)
        val max = read(fixture(rate=1048575,channels=8,bits=32,samples=0xfffffffffL))
        assertEquals(0xfffffffffL,max.declaredSamples)
        assertEquals(1048575,max.sampleRate)
        assertEquals(8,max.channels)
        assertEquals(32,max.bits)
        denied { read(bytes,41) }
        denied { read(bytes.copyOf(41),null) }
        denied { read(unknown,45) }
        assertEquals(false,read(unknown,46).lastMetadata)
        val knownNoFrameBounds = bytes.copyOf().also { it.fill(0,12,18) }
        denied { read(knownNoFrameBounds,42) }
        assertEquals(0x123456789L,read(knownNoFrameBounds,43).declaredSamples)
        denied { read(bytes,42+4095L) }
        assertEquals(4096,read(bytes,42+4096L).maxFrame)
        val moreMetadata = fixture(last=false)
        denied { read(moreMetadata,42+4+4095L) }
        assertEquals(4096,read(moreMetadata,42+4+4096L).maxFrame)
        val minOnly = bytes.copyOf().also { it.fill(0,15,18) }
        denied { read(minOnly,42+31L) }
        assertEquals(32,read(minOnly,42+32L).minFrame)
        assertEquals(4096,read(bytes.copyOf(42),null).maxFrame) // unknown length: no size inference
        denied { read(fixture(rate=0)) }
        denied { read(fixture(bits=3)) }
        for ((offset,value) in listOf(0 to 0,4 to 0x81,7 to 33,9 to 15,10 to 0,12 to 1)) {
            denied { read(bytes.copyOf().also { it[offset]=value.toByte() }) }
        }
        denied { FlacStreamInfoPreview.read({ error("Cancelled open") },null,{ true }) }
        var stopped=false
        var cancelledClosed=false
        denied { FlacStreamInfoPreview.read({
            object : ByteArrayInputStream(bytes) {
                override fun read(b: ByteArray,off: Int,len: Int): Int {
                    stopped=true
                    return super.read(b,off,len)
                }
                override fun close() { cancelledClosed=true }
            }
        },null,{ stopped }) }
        assertTrue(cancelledClosed)
        denied { FlacStreamInfoPreview.read({
            object : InputStream() {
                override fun read()=0
                override fun read(b: ByteArray,off: Int,len: Int)=0
            }
        },null) }
        denied { FlacStreamInfoPreview.read({
            object : ByteArrayInputStream(bytes) {
                override fun close() { throw IOException("Synthetic close failure") }
            }
        },null) }
        val row=DirectoryEntry("id","a.FLAC","application/octet-stream",50,null)
        val listing=DirectoryResult.Entries(listOf(row),true)
        assertTrue(FlacStreamInfoPreview.eligible(row,listing))
        assertFalse(FlacStreamInfoPreview.eligible(row.copy(),listing))
        val short=row.copy(sizeBytes=41)
        assertFalse(FlacStreamInfoPreview.eligible(short,DirectoryResult.Entries(listOf(short),true)))
    }
}
