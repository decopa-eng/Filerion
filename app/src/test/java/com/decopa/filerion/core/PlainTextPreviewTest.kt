package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class PlainTextPreviewTest {
    private fun read(bytes: ByteArray) = PlainTextPreview.read({ ByteArrayInputStream(bytes) })
    private fun expectIo(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        throw AssertionError("Expected IOException")
    }

    @Test fun onlyObservedPlainTextEligible() {
        val e = DirectoryEntry("id", "x", "text/plain", null, null)
        val listing = DirectoryResult.Entries(listOf(e), false)
        assertTrue(PlainTextPreview.eligible(e, listing))
        assertFalse(PlainTextPreview.eligible(e.copy(), listing))
        assertFalse(PlainTextPreview.eligible(e,listing.copy(entries=listOf(e,e))))
        assertFalse(PlainTextPreview.eligible(e,listing.copy(entries=listOf(e.copy(),e))))
        assertFalse(PlainTextPreview.eligible(e,listing.copy(entries=listOf(e,e.copy(displayName="alias")))))
        val others = List(DirectoryListing.MAX_ENTRIES-1) { e.copy(documentId="other"+it) }
        assertTrue(PlainTextPreview.eligible(e,listing.copy(entries=others+e)))
        assertFalse(PlainTextPreview.eligible(e,listing.copy(entries=others+e+e.copy(documentId="extra"))))
        for (mime in listOf(null, "text/html", "application/pdf", "vnd.android.document/directory")) {
            val other = e.copy(mimeType = mime)
            assertFalse(PlainTextPreview.eligible(other, DirectoryResult.Entries(listOf(other), true)))
        }
    }
    @Test fun utf8AndLineBreaksPreserved() {
        assertEquals(TextPreview("Türkçe\n日本語\t😀", false), read("Türkçe\n日本語\t😀".toByteArray()))
    }
    @Test fun emptyAndBomHandled() {
        assertEquals(TextPreview("", false), read(byteArrayOf()))
        assertEquals(TextPreview("abc", false), read("\uFEFFabc".toByteArray()))
        val bytes = "\uFEFFA\nB\r\t\u202E😀".toByteArray()
        for (size in listOf(null,bytes.size.toLong())) {
            var opens = 0
            val observation = PlainTextPreview.readWithDigest({
                opens++
                ByteArrayInputStream(bytes)
            },size)
            assertEquals(1,opens)
            assertEquals(TextPreview("A\nB\r\t\uFFFD😀",false,
                "b38928e1f1c22b1ff6c07bf469044ac1eced33f447636aa6f34976fa4457afbc"),observation)
        }
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            PlainTextPreview.readWithDigest({ ByteArrayInputStream(byteArrayOf()) },0).sourceSha256)
    }
    @Test fun explicitUtf16BomPreviewPreservesBoundariesAndRawDigest() {
        fun observe(bytes: ByteArray,size: Long? = bytes.size.toLong()) =
            PlainTextPreview.readUtf16WithDigest({ ByteArrayInputStream(bytes) },size) { false }
        val original = "Türkçe\r\n😀\t\u202E"
        for ((bom,encoding) in listOf(byteArrayOf(0xff.toByte(),0xfe.toByte()) to Charsets.UTF_16LE,
            byteArrayOf(0xfe.toByte(),0xff.toByte()) to Charsets.UTF_16BE)) {
            val bytes = bom+original.toByteArray(encoding)
            val preview = observe(bytes)
            assertEquals("Türkçe\r\n😀\t\uFFFD",preview.text)
            assertFalse(preview.truncated)
            assertEquals(StagedCopy.hashExact({ ByteArrayInputStream(bytes) },bytes.size.toLong(),
                ByteArray(64)) { false }.sha256,preview.sourceSha256)
            assertEquals(preview,observe(bytes,null))
            assertEquals("",observe(bom).text)
            expectIo { read(bytes) }
            expectIo { observe(bytes.copyOf(bytes.size-1)) }
            expectIo { observe(bytes,bytes.size.toLong()+1) }
            expectIo { observe(bom+"x\u0000".toByteArray(encoding)) }
            val large = bom+("x".repeat(8191)+"😀"+"y".repeat(33000)).toByteArray(encoding)
            val clipped = observe(large)
            assertEquals("x".repeat(8191),clipped.text)
            assertTrue(clipped.truncated)
            assertNull(clipped.sourceSha256)
        }
        for (bad in listOf(byteArrayOf(),byteArrayOf(0xff.toByte()),"text".toByteArray(),
            "text".toByteArray(Charsets.UTF_16LE),byteArrayOf(0xff.toByte(),0xfe.toByte(),0,0,97,0,0,0),
            byteArrayOf(0,0,0xfe.toByte(),0xff.toByte(),0,0,0,97)))
            expectIo { observe(bad) }
        expectIo { PlainTextPreview.readUtf16WithDigest({ error("cancelled open") },null) { true } }
    }

    @Test fun malformedAndIncompleteUtf8RejectedAtEof() {
        expectIo { read(byteArrayOf(0xc3.toByte(), 0x28)) }
        expectIo { read(byteArrayOf(0xe2.toByte(), 0x82.toByte())) }
    }
    @Test fun binaryControlsRejectedAndBidiSanitized() {
        expectIo { read(byteArrayOf(97, 0, 98)) }
        assertEquals("a\ufffdb", read("a\u202eb".toByteArray()).text)
    }
    @Test fun htmlRemainsLiteralPlainText() {
        val html = "<script>alert(1)</script><img src=\"https://example.invalid/a\"><a href=\"https://example.invalid\">link</a>"
        val entry = DirectoryEntry("html","page.HTML","text/html",null,null)
        val snapshot = DirectoryResult.Entries(listOf(entry),true)
        assertTrue(PlainTextPreview.htmlSourceEligible(entry,snapshot))
        assertFalse(PlainTextPreview.eligible(entry,snapshot))
        assertFalse(PlainTextPreview.htmlSourceEligible(entry.copy(),snapshot))
        assertFalse(PlainTextPreview.htmlSourceEligible(entry,snapshot.copy(entries=listOf(entry,entry.copy()))))
        for (bad in listOf(entry.copy(displayName="page.pdf"),entry.copy(mimeType="text/plain"))) {
            assertFalse(PlainTextPreview.htmlSourceEligible(bad,snapshot.copy(entries=listOf(bad))))
        }
        val bytes = html.toByteArray()
        var opens = 0
        val observed = PlainTextPreview.readWithDigest({ opens++; ByteArrayInputStream(bytes) },bytes.size.toLong())
        assertEquals(1,opens)
        assertEquals(html,observed.text)
        assertFalse(observed.truncated)
        assertEquals(StagedCopy.hashExact({ ByteArrayInputStream(bytes) },bytes.size.toLong(),ByteArray(64)) { false }.sha256,observed.sourceSha256)
    }
    @Test fun literalMarkupSourcesNeverRequireRenderingAndUseExactObservedRows() {
        val fixtures = listOf(
            Triple("page.html","text/html","<script>alert(1)</script>"),
            Triple("readme.MD","text/markdown","![image](https://example.invalid/a)"),
            Triple("document.xml","application/xml","<!DOCTYPE x SYSTEM \"https://example.invalid/dtd\"><x/>"),
            Triple("config.JSON","application/json","{\"literal\":\"<script>alert(1)</script>\"}"),
            Triple("table.CSV","text/csv","name,value\nitem,=1+2"),
            Triple("table.csv","application/csv","name;value\nitem;=1+2"),
            Triple("diagram.SVG","image/svg+xml","<svg><script>alert(1)</script><image href=\"https://example.invalid/a\"/></svg>")
        )
        for ((name,mime,source) in fixtures) {
            val row = DirectoryEntry("id",name,mime,source.toByteArray().size.toLong(),null)
            val listing = DirectoryResult.Entries(listOf(row),true)
            assertTrue(PlainTextPreview.literalSourceEligible(row,listing))
            assertFalse(PlainTextPreview.literalSourceEligible(row.copy(),listing))
            assertFalse(PlainTextPreview.literalSourceEligible(row,listing.copy(entries=listOf(row,row.copy()))))
            for (bad in listOf(row.copy(displayName="wrong.bin"),row.copy(mimeType="application/octet-stream"))) {
                assertFalse(PlainTextPreview.literalSourceEligible(bad,listing.copy(entries=listOf(bad))))
            }
            val bytes = source.toByteArray(Charsets.UTF_8)
            val preview = PlainTextPreview.readWithDigest({ ByteArrayInputStream(bytes) },bytes.size.toLong())
            assertEquals(source,preview.text)
            assertFalse(preview.truncated)
            assertEquals(StagedCopy.hashExact({ ByteArrayInputStream(bytes) },bytes.size.toLong(),ByteArray(64)) { false }.sha256,preview.sourceSha256)
        }
    }
    @Test fun byteLimitConsumesAtMostOneExtraByteAndCloses() {
        var consumed = 0
        var closed = false
        val stream = object : InputStream() {
            override fun read() = error("Bulk read expected")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                b.fill(97, off, off + len)
                consumed += len
                return len
            }
            override fun close() { closed = true }
        }
        val result = PlainTextPreview.read({ stream })
        assertEquals(PlainTextPreview.MAX_BYTES + 1, consumed)
        assertEquals(PlainTextPreview.MAX_CHARS, result.text.length)
        assertTrue(result.truncated)
        assertTrue(closed)
    }
    @Test fun truncatedUtf8AtByteBoundaryDoesNotProduceReplacementCharacter() {
        val text = "a".repeat(PlainTextPreview.MAX_BYTES - 1) + "€"
        val result = read(text.toByteArray())
        assertTrue(result.truncated)
        assertFalse(result.text.contains('\ufffd'))
    }
    @Test fun characterLimitDoesNotSplitSurrogatePair() {
        val result = read(("a".repeat(PlainTextPreview.MAX_CHARS - 1) + "😀").toByteArray())
        assertEquals(PlainTextPreview.MAX_CHARS - 1, result.text.length)
        assertTrue(result.truncated)
    }
    @Test fun exactCharacterLimitNotTruncated() {
        assertFalse(read("a".repeat(PlainTextPreview.MAX_CHARS).toByteArray()).truncated)
        for (size in listOf(PlainTextPreview.MAX_CHARS+1,PlainTextPreview.MAX_BYTES+1)) {
            val bytes = ByteArray(size) { 97 }
            val observed = PlainTextPreview.readWithDigest({ ByteArrayInputStream(bytes) },size.toLong())
            assertTrue(observed.truncated)
            assertNull(observed.sourceSha256)
        }
    }
    @Test fun cancellationBeforeOpenAndDuringReadCloses() {
        expectIo { PlainTextPreview.read({ error("Must not open") }, { true }) }
        var stopped = false
        var closed = false
        val stream = object : ByteArrayInputStream(byteArrayOf(97)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                stopped = true
                return super.read(b, off, len)
            }
            override fun close() { closed = true }
        }
        expectIo { PlainTextPreview.read({ stream }, { stopped }) }
        assertTrue(closed)
    }
    @Test fun zeroProgressRejected() {
        val stream = object : InputStream() {
            override fun read() = 0
            override fun read(b: ByteArray, off: Int, len: Int) = 0
        }
        expectIo { PlainTextPreview.read({ stream }) }
    }

    @Test fun decodedPrefixKeepsSanitizationAndClearsBorrowedBytesOnEveryExit() {
        fun inspect(text: String, cancel: Boolean = false): TextPreview? {
            var captured: ByteArray? = null
            var closed = false
            val stream = object : ByteArrayInputStream(text.toByteArray()) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    captured = b
                    return super.read(b, off, len)
                }
                override fun close() { closed = true; super.close() }
            }
            try {
                return PlainTextPreview.read({ stream }, { cancel && closed })
            } catch (_: IOException) {
                return null
            } finally {
                assertTrue(closed)
                assertTrue(requireNotNull(captured).all { it == 0.toByte() })
            }
        }
        assertEquals(TextPreview("A\nB\r\t\uFFFD😀", false),
            inspect("\uFEFFA\nB\r\t\u202E😀"))
        assertNull(inspect("a".repeat(PlainTextPreview.MAX_CHARS) + "\u0000"))
        assertNull(inspect("sensitive", cancel = true))
    }

    @Test fun declaredLengthMismatchNeverAppearsAsCompleteOrValidPrefix() {
        fun observed(bytes: ByteArray, expected: Long?): TextPreview =
            PlainTextPreview.readObserved({ ByteArrayInputStream(bytes) },expected)
        val small = "abc".toByteArray()
        var borrowed: ByteArray? = null
        val exact = PlainTextPreview.readObserved({ object : ByteArrayInputStream(small) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                borrowed = b
                return super.read(b,off,len)
            }
        } },3)
        assertEquals(TextPreview("abc",false),exact)
        assertEquals(4,requireNotNull(borrowed).size)
        assertTrue(requireNotNull(borrowed).all { it == 0.toByte() })
        assertEquals(TextPreview("abc",false),observed(small,null))
        for (closeFails in listOf(false,true)) {
            var closed = false
            var scratch: ByteArray? = null
            val stream = object : ByteArrayInputStream(small) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    scratch = b
                    return super.read(b,off,len)
                }
                override fun close() {
                    closed = true
                    if (closeFails) throw IOException("close failed")
                }
            }
            expectIo { PlainTextPreview.readObserved({ stream },3) { closed } }
            assertTrue(closed)
            assertEquals(4,requireNotNull(scratch).size)
            assertTrue(requireNotNull(scratch).all { it == 0.toByte() })
        }
        assertEquals(TextPreview("",false),observed(byteArrayOf(),0))
        for (wrong in listOf(0L,2L,4L,Long.MAX_VALUE)) {
            var captured: ByteArray? = null
            expectIo { PlainTextPreview.readObserved({ object : ByteArrayInputStream(small) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    captured = b
                    return super.read(b,off,len)
                }
            } },wrong) }
            assertEquals(wrong.coerceAtMost(PlainTextPreview.MAX_BYTES.toLong()).toInt()+1,
                requireNotNull(captured).size)
            assertTrue(requireNotNull(captured).all { it == 0.toByte() })
        }
        val cap = PlainTextPreview.MAX_BYTES
        val prefix = ByteArray(cap+1) { 97 }
        assertTrue(observed(prefix,Long.MAX_VALUE).truncated)
        assertTrue(observed(prefix,(cap+1).toLong()).truncated)
        expectIo { observed(prefix,cap.toLong()) }
        expectIo { observed(prefix.copyOf(cap),(cap+1).toLong()) }
        assertTrue(observed(prefix.copyOf(cap),cap.toLong()).truncated) // Display cap, not byte mismatch.
        expectIo { PlainTextPreview.readObserved({ error("Must not open") },-1) }
        expectIo { PlainTextPreview.readWithDigest({ ByteArrayInputStream(small) },2) }
        expectIo { PlainTextPreview.readWithDigest({ error("Must not open") },3) { true } }
        expectIo { PlainTextPreview.readWithDigest({ object : ByteArrayInputStream(small) {
            override fun close() { throw IOException("close failed") }
        } },3) }
    }
}
