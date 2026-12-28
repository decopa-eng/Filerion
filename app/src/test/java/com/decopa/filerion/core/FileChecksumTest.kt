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
        val result = FileChecksum.read(row,listing(row),{ ByteArrayInputStream("abc".toByteArray()) })
        val expected = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertEquals(3L,result.bytes)
        assertEquals(expected,result.sha256)
        assertEquals(true,FileChecksum.matches(result,expected.uppercase(java.util.Locale.ROOT)))
        assertEquals(false,FileChecksum.matches(result,"0".repeat(64)))
        for (bad in listOf("",expected+" ",expected+"  example.txt","sha256:"+expected,
            "ａ"+expected.drop(1),"g"+expected.drop(1))) assertNull(FileChecksum.matches(result,bad))
    }

    @Test fun staleUnknownFolderAndOversizeNeverOpenSource() {
        val row = file()
        assertFalse(FileChecksum.eligible(row.copy(),listing(row)))
        assertFalse(FileChecksum.eligible(row,listing(row,row.copy())))
        for (bad in listOf(file(null),file(FileChecksum.MAX_BYTES+1),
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
            rejects { FileChecksum.read(row,listing(row),{
                object : ByteArrayInputStream(ByteArray(size)) {
                    override fun close() { closed=true; super.close() }
                }
            }) }
            assertTrue(closed)
        }
        var cancelled=false
        rejects { FileChecksum.read(row,listing(row),{
            object : ByteArrayInputStream("abc".toByteArray()) {
                override fun close() { cancelled=true; super.close() }
            }
        },{ cancelled }) }
        val empty=file(0)
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            FileChecksum.read(empty,listing(empty),{ ByteArrayInputStream(byteArrayOf()) }).sha256)
    }
}
