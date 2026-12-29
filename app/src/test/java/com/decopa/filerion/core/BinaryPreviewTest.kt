package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class BinaryPreviewTest {
    private fun read(bytes: ByteArray) = BinaryPreview.read({ ByteArrayInputStream(bytes) })
    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected preview") } catch (_: IOException) { }
    }

    @Test fun unsignedHexOffsetsAndAsciiAreExactAndSafe() {
        val bytes = byteArrayOf(0,65,0x7f,0x80.toByte(),0xff.toByte(),10,32,126)
        val preview = read(bytes)
        assertEquals(8,preview.bytes)
        assertFalse(preview.truncated)
        assertTrue(preview.text.startsWith("00000000  00 41 7F 80 FF 0A 20 7E "))
        assertTrue(preview.text.endsWith("|.A.... ~|"))
        assertTrue(preview.text.all { it.code in 32..126 })
        assertEquals(HexPreview("",0,false),read(byteArrayOf()))
        val lines = read(ByteArray(17){it.toByte()}).text.lines()
        assertEquals(2,lines.size)
        assertTrue(lines[1].startsWith("00000010  10 "))
    }

    @Test fun boundedPrefixAndEligibilityNeverTrustDeclaredSize() {
        val file = DirectoryEntry("id","x","application/octet-stream",Long.MAX_VALUE,null)
        val snapshot = DirectoryResult.Entries(listOf(file),false)
        assertTrue(BinaryPreview.eligible(file,snapshot))
        assertFalse(BinaryPreview.eligible(file.copy(),snapshot))
        assertFalse(BinaryPreview.eligible(file,snapshot.copy(entries=listOf(file,file))))
        assertFalse(BinaryPreview.eligible(file,snapshot.copy(entries=listOf(file.copy(),file))))
        assertFalse(BinaryPreview.eligible(file,snapshot.copy(entries=listOf(file,file.copy(displayName="alias")))))
        val others = List(DirectoryListing.MAX_ENTRIES-1) { file.copy(documentId="other"+it) }
        assertTrue(BinaryPreview.eligible(file,snapshot.copy(entries=others+file)))
        assertFalse(BinaryPreview.eligible(file,snapshot.copy(entries=others+file+file.copy(documentId="extra"))))
        for (mime in listOf(null,"vnd.android.document/directory")) {
            val other=file.copy(mimeType=mime)
            assertFalse(BinaryPreview.eligible(other,DirectoryResult.Entries(listOf(other),true)))
        }
        assertFalse(read(ByteArray(BinaryPreview.MAX_BYTES)).truncated)
        var consumed=0
        var closed=false
        val preview=BinaryPreview.read({
            object : InputStream() {
                override fun read() = error("Bulk read expected")
                override fun read(b: ByteArray,off: Int,len: Int): Int {
                    b.fill(65,off,off+len); consumed+=len; return len
                }
                override fun close() { closed=true }
            }
        })
        assertEquals(BinaryPreview.MAX_BYTES+1,consumed)
        assertEquals(BinaryPreview.MAX_BYTES,preview.bytes)
        assertEquals(64,preview.text.lines().size)
        assertTrue(preview.truncated)
        assertTrue(closed)
    }

    @Test fun cancellationInvalidProgressAndCloseFailureNeverReturnPartialResult() {
        denied { BinaryPreview.read({ error("Must not open") },{ true }) }
        var stopped=false
        var closed=false
        denied {
            BinaryPreview.read({
                object : ByteArrayInputStream(byteArrayOf(1)) {
                    override fun read(b: ByteArray,off: Int,len: Int): Int {
                        stopped=true
                        return super.read(b,off,len)
                    }
                    override fun close() { closed=true }
                }
            },{ stopped })
        }
        assertTrue(closed)
        denied {
            BinaryPreview.read({
                object : InputStream() {
                    override fun read() = 0
                    override fun read(b: ByteArray,off: Int,len: Int) = 0
                }
            })
        }
        denied {
            BinaryPreview.read({
                object : ByteArrayInputStream(byteArrayOf(1)) {
                    override fun close() { throw IOException("Synthetic close failure") }
                }
            })
        }
    }

    @Test fun knownLengthMustMatchObservedBoundedPrefix() {
        fun observed(bytes: ByteArray, expected: Long?) =
            BinaryPreview.readObserved({ ByteArrayInputStream(bytes) },expected)
        val cap = BinaryPreview.MAX_BYTES
        val small = byteArrayOf(1,2,3)
        assertEquals(read(small),observed(small,3))
        assertEquals(read(small),observed(small,null))
        val digest = "039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81"
        for (length in listOf(null,3L)) {
            var opens = 0
            val result = BinaryPreview.readWithDigest({ opens++; ByteArrayInputStream(small) },length)
            assertEquals(1,opens)
            assertEquals(read(small).copy(sourceSha256=digest),result)
        }
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            BinaryPreview.readWithDigest({ ByteArrayInputStream(byteArrayOf()) },0L).sourceSha256)
        assertEquals("5f70bf18a086007016e948b04aed3b82103a36bea41755b6cddfaf10ace3c6ef",
            BinaryPreview.readWithDigest({ ByteArrayInputStream(ByteArray(cap)) },cap.toLong()).sourceSha256)
        for (length in listOf(null,(cap+1).toLong(),Long.MAX_VALUE)) {
            val result = BinaryPreview.readWithDigest({ ByteArrayInputStream(ByteArray(cap+1)) },length)
            assertTrue(result.truncated)
            assertNull(result.sourceSha256)
        }
        denied { BinaryPreview.readWithDigest({ ByteArrayInputStream(small) },2L) }
        denied { BinaryPreview.readWithDigest({ error("Must not open") },3L,{ true }) }
        denied { BinaryPreview.readWithDigest({ object : ByteArrayInputStream(small) {
            override fun close() { throw IOException("Synthetic close failure") }
        } },3L) }
        assertEquals(HexPreview("",0,false),observed(byteArrayOf(),0))
        for (wrong in listOf(0L,2L,4L,Long.MAX_VALUE)) denied { observed(small,wrong) }
        var consumed = 0
        var closed = false
        denied {
            BinaryPreview.readWithDigest({
                object : InputStream() {
                    override fun read() = error("Bulk read expected")
                    override fun read(b: ByteArray,off: Int,len: Int): Int {
                        b.fill(1,off,off+len)
                        consumed += len
                        return len
                    }
                    override fun close() { closed = true }
                }
            },2L)
        }
        assertEquals(3,consumed)
        assertTrue(closed)
        assertFalse(observed(ByteArray(cap),cap.toLong()).truncated)
        assertTrue(observed(ByteArray(cap+1),Long.MAX_VALUE).truncated)
        assertTrue(observed(ByteArray(cap+1),(cap+1).toLong()).truncated)
        denied { observed(ByteArray(cap+1),cap.toLong()) }
        denied { observed(ByteArray(cap),(cap+1).toLong()) }
        denied { BinaryPreview.readObserved({ error("Must not open") },-1) }
    }
}
