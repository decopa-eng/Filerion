package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class SqliteHeaderPreviewTest {
    private fun header(page: Int = 4096): ByteArray = ByteArray(100).also {
        "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII).copyInto(it)
        val b=ByteBuffer.wrap(it)
        b.putShort(16, (if (page==65536) 1 else page).toShort())
        it[18]=1; it[19]=1; it[21]=64; it[22]=32; it[23]=32
        b.putInt(24,7); b.putInt(28,3); b.putInt(44,4); b.putInt(56,1)
        b.putInt(60,-1); b.putInt(68,0x12345678); b.putInt(92,7); b.putInt(96,3053000)
    }
    private fun read(bytes: ByteArray) = SqliteHeaderPreview.read({ ByteArrayInputStream(bytes) })
    private fun denied(block: () -> Unit) {
        try { block(); fail("Invalid header accepted") } catch (_: IOException) { }
    }

    @Test fun headerFieldsAreUnsignedAndSizeIsOnlyAConditionalHeaderClaim() {
        val a=read(header())
        assertEquals(SqliteHeader(4096,0,1,1,3,4,1,4294967295L,0x12345678L,3053000L),a)
        val b=header(65536).also {
            it[18]=2; it[19]=2; it[20]=32
            ByteBuffer.wrap(it).putInt(28,-2).putInt(56,3)
        }
        val observed=read(b)
        assertEquals(65536,observed.pageBytes)
        assertEquals(2,observed.writeVersion)
        assertEquals(2,observed.readVersion)
        assertEquals(4294967294L,observed.headerPages)
        assertEquals(3,observed.encoding)
        assertNull(read(b.copyOf().also { ByteBuffer.wrap(it).putInt(92,8) }).headerPages)
        assertNull(read(header().also { ByteBuffer.wrap(it).putInt(28,0) }).headerPages)
        assertEquals(0,read(header().also { ByteBuffer.wrap(it).putInt(44,0).putInt(56,0) }).schemaFormat)
    }

    @Test fun boundedReadAndStrictHeaderRejectUnsupportedOrTruncatedInputs() {
        for (n in listOf(0,15,99)) denied { read(header().copyOf(n)) }
        for (page in listOf(0,256,513,32767)) denied { read(header(page)) }
        for ((offset,value) in listOf(0 to 0,18 to 3,19 to 0,21 to 63,22 to 0,72 to 1)) {
            denied { read(header().also { it[offset]=value.toByte() }) }
        }
        denied { read(header(512).also { it[20]=33 }) }
        denied { read(header().also { ByteBuffer.wrap(it).putInt(44,5) }) }
        denied { read(header().also { ByteBuffer.wrap(it).putInt(56,4) }) }
        var consumed=0
        var closed=false
        val input=header()+ByteArray(8192)
        val observed=SqliteHeaderPreview.read({
            object : ByteArrayInputStream(input) {
                override fun read(b: ByteArray,off: Int,len: Int): Int =
                    super.read(b,off,minOf(len,13)).also { if (it>0) consumed+=it }
                override fun close() { closed=true }
            }
        })
        assertEquals(100,consumed)
        assertTrue(closed)
        assertEquals(4096,observed.pageBytes)
    }

    @Test fun selectionAndCancellationDoNotAllowPartialResults() {
        val file=DirectoryEntry("id","sample.SQLITE3","application/octet-stream",1,null)
        val listing=DirectoryResult.Entries(listOf(file),false)
        assertTrue(SqliteHeaderPreview.eligible(file,listing))
        assertFalse(SqliteHeaderPreview.eligible(file.copy(),listing))
        val folder=file.copy(mimeType="vnd.android.document/directory")
        assertFalse(SqliteHeaderPreview.eligible(folder,DirectoryResult.Entries(listOf(folder),true)))
        denied { SqliteHeaderPreview.read({ error("Cancelled open") },{ true }) }
        var stopped=false
        var closed=false
        denied {
            SqliteHeaderPreview.read({
                object : ByteArrayInputStream(header()) {
                    override fun read(b: ByteArray,off: Int,len: Int): Int {
                        stopped=true
                        return super.read(b,off,len)
                    }
                    override fun close() { closed=true }
                }
            },{ stopped })
        }
        assertTrue(closed)
        denied { SqliteHeaderPreview.read({
            object : InputStream() {
                override fun read() = 0
                override fun read(b: ByteArray,off: Int,len: Int) = 0
            }
        }) }
        denied { SqliteHeaderPreview.read({
            object : ByteArrayInputStream(header()) {
                override fun close() { throw IOException("Synthetic close failure") }
            }
        }) }
    }
}
