package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPOutputStream
import org.junit.Assert.*
import org.junit.Test

class GzipExtractionTest {
    private fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        GZIPOutputStream(this).use { it.write(bytes) }
    }.toByteArray()
    private fun decode(bytes: ByteArray,expected: Long? = bytes.size.toLong()): ByteArray =
        GzipExtraction.open(ByteArrayInputStream(bytes),expected,{ false }).use { it.readBytes() }
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }
    @Test fun strictSingleMemberAndSafeOutputName() {
        val text = "Türkçe metin".repeat(9000).toByteArray()
        val bytes = gzip(text)
        assertArrayEquals(text,decode(bytes))
        assertArrayEquals(text,decode(bytes,null))
        assertArrayEquals(byteArrayOf(),decode(gzip(byteArrayOf())))
        val named = bytes.copyOfRange(0,10).also { it[3] = 8 } +
            "../untrusted".toByteArray() + byteArrayOf(0) + bytes.copyOfRange(10,bytes.size)
        assertArrayEquals(text,decode(named))
        assertEquals("report.tar",GzipExtraction.outputName("report.tar.gz"))
        assertNull(GzipExtraction.outputName("../file.gz"))
        assertNull(GzipExtraction.outputName(".gz"))
        val row = DirectoryEntry("id","report.gz","application/gzip",bytes.size.toLong(),null)
        val listing = DirectoryResult.Entries(listOf(row),true)
        assertTrue(GzipExtraction.eligible(row,listing))
        assertFalse(GzipExtraction.eligible(row.copy(),listing))
    }
    @Test fun rejectsCorruptionTrailingMembersSizeAndCancellation() {
        val bytes = gzip("payload".toByteArray())
        reject { decode(bytes.copyOf().also { it[it.size-8] = (it[it.size-8].toInt() xor 1).toByte() }) }
        reject { decode(bytes.copyOf().also { it[it.size-4] = (it[it.size-4].toInt() xor 1).toByte() }) }
        reject { decode(bytes.copyOf(bytes.size-1)) }
        reject { decode(bytes+byteArrayOf(0)) }
        reject { decode(bytes+bytes) }
        reject { decode(bytes,bytes.size.toLong()+1) }
        reject { decode(bytes,bytes.size.toLong()-1) }
        reject { decode(bytes.copyOf().also { it[3] = 0x20 }) }
        reject { GzipExtraction.open(ByteArrayInputStream(bytes),null,{ true }).close() }
        // Compress a large synthetic zero stream without allocating expanded bytes.
        val bomb = ByteArrayOutputStream().apply {
            GZIPOutputStream(this).use { out ->
                val chunk = ByteArray(32768)
                repeat((GzipExtraction.MAX_EXPANDED/chunk.size).toInt()) { out.write(chunk) }
                out.write(0)
            }
        }.toByteArray()
        reject {
            GzipExtraction.open(ByteArrayInputStream(bomb),bomb.size.toLong(),{ false }).use { input ->
                val chunk = ByteArray(32768)
                while (input.read(chunk) != -1) { /* bounded streaming */ }
            }
        }
    }
}
