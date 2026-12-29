package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class FileChecksumTest {
    private fun file(size: Long? = 3) = DirectoryEntry("id","example.txt","text/plain",size,null)
    private fun listing(vararg items: DirectoryEntry) = DirectoryResult.Entries(items.toList(),false)
    private fun rejects(action: () -> Unit) {
        try { action(); fail("Expected IOException") } catch (_: IOException) {}
    }

    @Test fun exactObservedBytesAndStrictExpectedDigestComparison() {
        val row = file()
        var captured: ByteArray? = null
        val result = FileChecksum.read(row,listing(row),{ object : ByteArrayInputStream("abc".toByteArray()) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                captured = b
                return super.read(b,off,len)
            }
        } })
        assertEquals(4,requireNotNull(captured).size)
        assertTrue(requireNotNull(captured).all { it == 0.toByte() })
        val expected = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertEquals(3L,result.bytes)
        assertEquals(expected,result.sha256)
        assertEquals(true,FileChecksum.matches(result,expected.uppercase(java.util.Locale.ROOT)))
        assertEquals(false,FileChecksum.matches(result,"0".repeat(64)))
        for (bad in listOf("",expected+" ",expected+"  example.txt","sha256:"+expected,
            "ａ"+expected.drop(1),"g"+expected.drop(1))) {
            assertNull(FileChecksum.matches(result,bad))
            assertNull(FileChecksum.matchesDigest(expected,bad))
            assertNull(FileChecksum.matchesDigest(bad,expected))
        }
        assertEquals(true,FileChecksum.matchesDigest(expected,expected.uppercase(java.util.Locale.ROOT)))
        assertEquals(false,FileChecksum.matchesDigest(expected,"0".repeat(64)))
    }

    @Test fun staleUnknownMimeFolderAndOversizeNeverOpenSource() {
        val row = file()
        assertFalse(FileChecksum.eligible(row.copy(),listing(row)))
        assertFalse(FileChecksum.eligible(row,listing(row,row.copy())))
        val others = List(DirectoryListing.MAX_ENTRIES-1) { row.copy(documentId="other"+it) }
        assertTrue(FileChecksum.eligible(row,DirectoryResult.Entries(others+row,false)))
        for (rows in listOf(listOf(row,row),listOf(row.copy(),row),listOf(row,row.copy(displayName="alias")),
            others+row+row.copy(documentId="extra"))) {
            val ambiguous = DirectoryResult.Entries(rows,false)
            assertFalse(FileChecksum.eligible(row,ambiguous))
            rejects { FileChecksum.read(row,ambiguous,{ error("Must not open") }) }
        }
        for (bad in listOf(file(FileChecksum.MAX_BYTES+1),
            row.copy(mimeType=null),row.copy(mimeType="vnd.android.document/directory"),
            row.copy(mimeType="invalid mime"))) {
            assertFalse(FileChecksum.eligible(bad,listing(bad)))
            rejects { FileChecksum.read(bad,listing(bad),{ error("Must not open") }) }
        }
        rejects { FileChecksum.read(row.copy(),listing(row),{ error("Must not open") }) }
        rejects { FileChecksum.read(row,listing(row),{ error("Must not open") },{ true }) }
    }

    @Test fun changedLengthAndLateCancellationDoNotReturnEvidence() {
        val row = file()
        for (size in listOf(2,4)) {
            var closed=false
            var captured: ByteArray? = null
            rejects { FileChecksum.read(row,listing(row),{
                object : ByteArrayInputStream(ByteArray(size) { 7 }) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        captured = b
                        return super.read(b,off,len)
                    }
                    override fun close() { closed=true; super.close() }
                }
            }) }
            assertTrue(closed)
            assertEquals(4,requireNotNull(captured).size)
            assertTrue(requireNotNull(captured).all { it == 0.toByte() })
        }
        var cancelled=false
        rejects { FileChecksum.read(row,listing(row),{
            object : ByteArrayInputStream("abc".toByteArray()) {
                override fun close() { cancelled=true; super.close() }
            }
        },{ cancelled }) }
        val empty=file(0)
        var emptyBuffer: ByteArray? = null
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            FileChecksum.read(empty,listing(empty),{ object : ByteArrayInputStream(byteArrayOf()) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    emptyBuffer = b
                    return super.read(b,off,len)
                }
            } }).sha256)
        assertEquals(1,requireNotNull(emptyBuffer).size)
        rejects { FileChecksum.read(empty,listing(empty),{ ByteArrayInputStream(byteArrayOf(1)) }) }
    }

    @Test fun unknownSizeReadsActualBytesAndRejectsOverflowWithoutEvidence() {
        val row=file(null)
        val l=listing(row)
        assertTrue(FileChecksum.eligible(row,l))
        val observed=FileChecksum.read(row,l,{ ByteArrayInputStream("abc".toByteArray()) })
        assertEquals(3L,observed.bytes)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",observed.sha256)
        var remaining=FileChecksum.MAX_BYTES+1
        var closed=false
        rejects { FileChecksum.read(row,l,{
            object : java.io.InputStream() {
                override fun read(): Int = error("Use bounded buffered reads")
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (remaining==0L) return -1
                    val n=minOf(remaining,len.toLong()).toInt()
                    java.util.Arrays.fill(b,off,off+n,0.toByte())
                    remaining-=n
                    return n
                }
                override fun close() { closed=true }
            }
        }) }
        assertEquals(0L,remaining)
        assertTrue(closed)
    }

    @Test fun oversizedDigestInsertionCannotRetainAnApparentlyValidValue() {
        val expected="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        val observed=StagedCopyEvidence(3,expected)
        assertNull(FileChecksum.overflowReplacement(0,64))
        assertNull(FileChecksum.overflowReplacement(63,1))
        for ((remaining,inserted) in listOf(0 to 65,32 to 64,64 to 1,0 to Int.MAX_VALUE)) {
            val marker=requireNotNull(FileChecksum.overflowReplacement(remaining,inserted))
            val value=expected.take(remaining)+marker
            assertTrue(value.length<=65)
            assertNull(FileChecksum.matches(observed,value))
        }
        assertEquals("",FileChecksum.overflowReplacement(65,1))
        assertNull(FileChecksum.overflowReplacement(64,0))
    }
}
