package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class TextDraftPolicyTest {
    private fun read(text: String): TextDraft {
        val bytes = text.toByteArray(Charsets.UTF_8)
        return TextDraftPolicy.read({ ByteArrayInputStream(bytes) }, bytes.size.toLong())
    }
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }

    @Test fun exactBomAndMixedLineEndingsPreserved() {
        val source = "\uFEFFa\r\nb\rc\nTürkçe🙂\t"
        val draft = read(source)
        assertTrue(draft.bom)
        assertEquals(source.substring(1), draft.original)
        assertEquals(DraftStats(draft.original.length,source.toByteArray().size,4,false),draft.check(draft.original))
    }
    @Test fun emptyAndBomOnlyAreComplete() {
        assertEquals(DraftStats(0,0,1,false),read("").check(""))
        assertEquals(DraftStats(0,3,1,false),read("\uFEFF").check(""))
    }
    @Test fun editsAreComparedWithoutChangingOriginal() {
        val draft = read("a\r\n")
        assertTrue(draft.check("a\n").changed)
        assertEquals("a\r\n",draft.original)
        assertFalse(draft.check(draft.original).changed)
    }
    @Test fun supportedMimeRequiresExactObservedEntry() {
        val row = DirectoryEntry("id","code.kt","text/x-kotlin",20,null)
        val listing = DirectoryResult.Entries(listOf(row),false)
        assertTrue(TextDraftPolicy.eligible(row,listing))
        assertFalse(TextDraftPolicy.eligible(row.copy(),listing))
        for (bad in listOf(row.copy(mimeType="application/octet-stream"),row.copy(mimeType="text/html"),
            row.copy(sizeBytes=65537))) {
            assertFalse(TextDraftPolicy.eligible(bad,DirectoryResult.Entries(listOf(bad),true)))
        }
    }
    @Test fun unknownSizeRequiresActualCompleteRead() {
        val bytes = "hello".toByteArray()
        assertEquals("hello",TextDraftPolicy.read({ ByteArrayInputStream(bytes) },null).original)
        reject { TextDraftPolicy.read({ ByteArrayInputStream(bytes) },4) }
        reject { TextDraftPolicy.read({ ByteArrayInputStream(bytes) },6) }
    }
    @Test fun rejectsMalformedUtf8AndUnpairedSurrogate() {
        reject { TextDraftPolicy.read({ ByteArrayInputStream(byteArrayOf(0xc3.toByte())) },null) }
        reject { read("a").check("\ud800") }
    }
    @Test fun rejectsControlsRatherThanSilentlyReplacingThem() {
        for (bad in listOf("\u0000","\u202e","\u2066","\u200f","\uFEFF","\u2028","\u061c")) {
            reject { read("a$bad") }
            reject { read("a").check(bad) }
        }
    }
    @Test fun charLimitRejectsRatherThanTruncates() {
        assertEquals(16384,read("a".repeat(16384)).original.length)
        reject { read("a".repeat(16385)) }
        reject { read("").check("a".repeat(16385)) }
    }
    @Test fun byteBoundAndCancelledReadNeverOpenSource() {
        reject { TextDraftPolicy.read({ error("Must not open") },65537) }
        reject { TextDraftPolicy.read({ error("Must not open") },null) { true } }
        reject { TextDraftPolicy.read({ ByteArrayInputStream(ByteArray(65537){65}) },null) }
    }
    @Test fun invalidStreamProgressRejectedAndClosed() {
        var closed = false
        reject { TextDraftPolicy.read({
            object : java.io.InputStream() {
                override fun read() = 0
                override fun read(b: ByteArray, off: Int, len: Int) = 0
                override fun close() { closed = true }
            }
        },null) }
        assertTrue(closed)
    }
}
