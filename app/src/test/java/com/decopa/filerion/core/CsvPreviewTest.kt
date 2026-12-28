package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class CsvPreviewTest {
    private val row = DirectoryEntry("csv","table.csv","text/csv",null,null)
    private val listing = DirectoryResult.Entries(listOf(row),true)
    private fun read(text: String, size: Long? = null) =
        CsvPreview.readObserved(row,listing,size,{ ByteArrayInputStream(text.toByteArray()) })
    private fun rejects(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }

    @Test fun completeCsvPreservesQuotedCellsWithoutExecutingContent() {
        val text = "\uFEFF\"Türkçe, başlık\",\"a\"\"b\",c\r\n\"x\ny\",=1+1,\r\n"
        val observation = read(text,text.toByteArray().size.toLong())
        assertEquals(3,observation.columns)
        assertEquals(CsvPreview.Separator.COMMA,observation.separator)
        assertEquals(listOf(listOf("Türkçe, başlık","a\"b","c"),
            listOf("x\ny","=1+1","")),observation.rows)
        assertEquals(listOf(listOf("","","")),read(",,").rows)
        assertEquals(listOf(listOf("")),read("\"\"").rows)
        assertEquals("\"x\\ny\\t\\\\\\\"\"",CsvPreview.displayCell("x\ny\t\\\""))
        assertEquals(listOf(listOf("a;b")),read("a;b").rows)
        val semicolon = "Ad;Fiyat;Not\r\n\"Türkçe; ürün\";12,50;\"a\"\"b\"\r\n"
        val bytes = semicolon.toByteArray()
        val regional = CsvPreview.readWithSeparator(row,listing,bytes.size.toLong(),
            CsvPreview.Separator.SEMICOLON,{ ByteArrayInputStream(bytes) })
        assertEquals(CsvPreview.Separator.SEMICOLON,regional.separator)
        assertEquals(3,regional.columns)
        assertEquals(listOf(listOf("Ad","Fiyat","Not"),listOf("Türkçe; ürün","12,50","a\"b")),
            regional.rows)
        rejects { read(semicolon) }
        val literalComma = CsvPreview.readWithSeparator(row,listing,null,CsvPreview.Separator.SEMICOLON,
            { ByteArrayInputStream("a,b;".toByteArray()) })
        assertEquals(listOf(listOf("a,b","")),literalComma.rows)
        assertTrue(CsvPreview.eligible(row,listing))
        assertFalse(CsvPreview.eligible(row.copy(),listing))
        assertFalse(CsvPreview.eligible(row,listing.copy(entries=listOf(row,row.copy()))))
        for (bad in listOf(row.copy(displayName="table.txt"),row.copy(mimeType="text/html"),
                           row.copy(sizeBytes=0L),row.copy(sizeBytes=PlainTextPreview.MAX_BYTES+1L))) {
            assertFalse(CsvPreview.eligible(bad,listing.copy(entries=listOf(bad))))
        }
    }

    @Test fun malformedOversizedOrIncompleteCsvFailsWithoutPartialTable() {
        for (bad in listOf("","\"unclosed","a\"b","\"a\"x","a,b\nc","a\rb","a,\u0000",
                           "x".repeat(PlainTextPreview.MAX_CHARS+1),
                           (1..129).joinToString("\n") { "a" },
                           (1..17).joinToString(",") { "a" })) rejects { read(bad) }
        assertEquals(128,read((1..128).joinToString("\n") { "a" }).rows.size)
        assertEquals(16,read((1..16).joinToString(",") { "a" }).columns)
        for (bad in listOf("a;b\nc","\"a\"x;b", (1..17).joinToString(";") { "a" }))
            rejects { CsvPreview.readWithSeparator(row,listing,null,CsvPreview.Separator.SEMICOLON,
                { ByteArrayInputStream(bad.toByteArray()) }) }
        rejects { read("a,b",2L) }
        rejects { read("a,b",4L) }
        rejects { CsvPreview.readObserved(row,listing,PlainTextPreview.MAX_BYTES+1L,{ error("opened") }) }
        rejects { CsvPreview.readObserved(row,listing,null,{ ByteArrayInputStream(byteArrayOf(0xc3.toByte(),0x28)) }) }
        rejects { CsvPreview.readObserved(row,listing,null,{ error("opened") },{ true }) }
        rejects { CsvPreview.readObserved(row,listing,null,{ object : ByteArrayInputStream("a".toByteArray()) {
            override fun close() { throw IOException("close failed") }
        } }) }
    }
}
