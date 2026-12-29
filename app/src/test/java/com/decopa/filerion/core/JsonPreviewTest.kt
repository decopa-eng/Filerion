package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class JsonPreviewTest {
    private val row = DirectoryEntry("json","data.json","application/json",null,null)
    private val listing = DirectoryResult.Entries(listOf(row),true)
    private fun read(text: String, size: Long? = null) =
        JsonPreview.readObserved(row,listing,size,{ ByteArrayInputStream(text.toByteArray()) })
    private fun rejects(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }

    @Test fun syntaxFormattingPreservesOrderDuplicateKeysAndLexicalValues() {
        val input = "\uFEFF{\"Türkçe\": [1e+09,-0,9007199254740993,true,null],\"Türkçe\":\"\\u0041\\nhttps://example.invalid\"}"
        val result = read(input,input.toByteArray().size.toLong())
        assertEquals("{\n  \"Türkçe\": [\n    1e+09,\n    -0,\n    9007199254740993,\n    true,\n    null\n  ],\n  \"Türkçe\": \"\\u0041\\nhttps://example.invalid\"\n}",result.text)
        assertEquals(8,result.values)
        assertEquals("443f35fa629752bf5cd9abfd02653f41a7f4189dde79543734b0b368a5522aa5",result.sourceSha256)
        var opens = 0
        val unknown = JsonPreview.readObserved(row,listing,null,{
            opens++
            ByteArrayInputStream(input.toByteArray())
        })
        assertEquals(1,opens)
        assertEquals(result,unknown)
        assertEquals("{}",read(" { } ").text)
        assertEquals("[]",read("[ ]").text)
        assertEquals("\"😀\"",read("\"😀\"").text)
        assertEquals("false",read("false").text)
        assertTrue(JsonPreview.eligible(row,listing))
        assertFalse(JsonPreview.eligible(row.copy(),listing))
        assertFalse(JsonPreview.eligible(row,listing.copy(entries=listOf(row,row.copy()))))
        for (bad in listOf(row.copy(displayName="data.txt"),row.copy(mimeType="text/html"),
                           row.copy(sizeBytes=0L),row.copy(sizeBytes=TextDraftPolicy.MAX_BYTES+1L))) {
            assertFalse(JsonPreview.eligible(bad,listing.copy(entries=listOf(bad))))
        }
    }

    @Test fun invalidSyntaxLimitsLengthAndCancellationNeverReturnPartialJson() {
        for (bad in listOf("","{","{\"a\":}","{\"a\":1,}","[1,]","[01]","1.","1e+",
                           "NaN","true false","// comment\n1","\"\\q\"","\"\\u12xz\"",
                           "\"a\nb\"","[1 2]","{\"a\" 1}","[+1]","[.1]"))
            rejects { read(bad) }
        assertEquals(17,read("[".repeat(16)+"0"+"]".repeat(16)).values)
        rejects { read("[".repeat(17)+"0"+"]".repeat(17)) }
        assertEquals(512,read((1..511).joinToString(",", "[", "]") { "0" }).values)
        rejects { read((1..512).joinToString(",", "[", "]") { "0" }) }
        rejects { read("\""+"x".repeat(TextDraftPolicy.MAX_CHARS)+"\"") }
        rejects { read("{}",1L) }
        rejects { read("{}",3L) }
        rejects { JsonPreview.readObserved(row,listing,null,{ error("opened") },{ true }) }
        rejects { JsonPreview.readObserved(row,listing,null,{ ByteArrayInputStream(byteArrayOf(0xc3.toByte(),0x28)) }) }
        rejects { JsonPreview.readObserved(row,listing,null,{ object : ByteArrayInputStream("{}".toByteArray()) {
            override fun close() { throw IOException("close failed") }
        } }) }
    }
}
