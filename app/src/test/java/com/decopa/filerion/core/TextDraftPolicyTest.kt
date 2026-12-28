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
        for (expected in listOf(0L,4L,5L,6L,null)) {
            var captured: ByteArray? = null
            var closed = false
            val stream = object : ByteArrayInputStream(bytes) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    captured = b
                    return super.read(b,off,len)
                }
                override fun close() { closed = true; super.close() }
            }
            if (expected == null || expected == 5L)
                assertEquals("hello",TextDraftPolicy.read({ stream },expected).original)
            else reject { TextDraftPolicy.read({ stream },expected) }
            assertTrue(closed)
            assertEquals((expected?.toInt() ?: TextDraftPolicy.MAX_BYTES)+1,requireNotNull(captured).size)
            assertTrue(requireNotNull(captured).all { it == 0.toByte() })
        }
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

    @Test fun literalReplacePreviewApplyUndoPreserveOriginalAndLineEndings() {
        val draft=read("\uFEFFa.*\r\na.*\nA.*")
        val session=DraftReplaceSession(draft)
        val review=session.preview(draft.original,"a.*","🙂")
        assertEquals(2,review.matches)
        assertEquals(0,review.first)
        assertEquals(3,review.end)
        assertTrue(session.canApply)
        val result=requireNotNull(session.apply(draft.original))
        assertEquals("🙂\r\n🙂\nA.*",result)
        assertEquals(draft.check(result).bytes,review.bytes)
        assertEquals("a.*\r\na.*\nA.*",draft.original)
        assertNull(session.apply(result))
        assertTrue(session.canUndo)
        assertEquals(draft.original,session.undo(result))
        assertNull(session.undo(draft.original))
    }

    @Test fun literalReplacementNonoverlapAndNoopAreExplicit() {
        val draft=read("aaaa")
        val session=DraftReplaceSession(draft)
        assertEquals(2,session.preview(draft.original,"aa","").matches)
        assertEquals("",session.apply(draft.original))
        assertEquals(0,session.preview("x","z","q").matches)
        assertFalse(session.canApply)
        assertEquals(1,session.preview("x","x","x").matches)
        assertFalse(session.canApply)
    }

    @Test fun literalReplacementRejectsStaleAndInvalidatedReviewAndUndo() {
        val draft=read("a")
        val session=DraftReplaceSession(draft)
        session.preview("a","a","b")
        assertNull(session.apply("changed"))
        session.preview("a","a","b")
        session.invalidatePreview()
        assertNull(session.apply("a"))
        session.preview("a","a","b")
        assertEquals("b",session.apply("a"))
        assertNull(session.undo("changed"))
        session.preview("a","a","b")
        assertEquals("b",session.apply("a"))
        session.edited()
        assertNull(session.undo("b"))
    }

    @Test fun literalReplacementBoundsAndMalformedTermsNeverLeavePendingPlan() {
        val draft=read("a".repeat(TextDraftPolicy.MAX_CHARS))
        val session=DraftReplaceSession(draft)
        session.preview("a","a","b")
        reject { session.preview(draft.original,"a","aa") }
        assertFalse(session.canApply)
        for (bad in listOf("","a".repeat(257),"\ud800","\u202e")) {
            reject { session.preview("a",bad,"b") }
            assertFalse(session.canApply)
        }
        reject { session.preview("a","a","\ud800") }
        assertFalse(session.canApply)
    }

    @Test fun exactUtf8ByteCountMatchesReferenceAndRejectsSurrogates() {
        val text = "a\u007e\u00a0\u07ff\u0800\uffff\uD800\uDC00\uDBFF\uDFFF\r\nx\ry\nz\t"
        for (bom in listOf(false,true)) {
            val stats = TextDraftPolicy.check(text,bom,true)
            assertEquals(text.toByteArray(Charsets.UTF_8).size + if (bom) 3 else 0,stats.bytes)
            assertEquals(4,stats.lines)
            assertEquals(text.length,stats.chars)
            assertTrue(stats.changed)
        }
        val max = "😀".repeat(TextDraftPolicy.MAX_CHARS/2)
        assertEquals(max,read("\uFEFF"+max).original)
        assertEquals(max.toByteArray().size+3,read("\uFEFF"+max).check(max).bytes)
        for (bad in listOf("\uD800","\uDC00","\uD800a","\uDC00\uD800","\uD800\uD800\uDC00"))
            reject { TextDraftPolicy.check(bad,false,true) }
    }

    @Test fun draftReadClearsBorrowedBufferOnSuccessFailureAndLateCancel() {
        fun inspect(text: String, cancel: Boolean = false, closeFails: Boolean = false): TextDraft? {
            val payload = text.toByteArray()
            var captured: ByteArray? = null
            var closed = false
            val stream = object : ByteArrayInputStream(payload) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    captured = b
                    return super.read(b, off, len)
                }
                override fun close() {
                    closed = true
                    super.close()
                    if (closeFails) throw IOException("close failed")
                }
            }
            try {
                return TextDraftPolicy.read({ stream },payload.size.toLong(),{ cancel && closed })
            } catch (_: IOException) {
                return null
            } finally {
                assertTrue(closed)
                assertEquals(payload.size+1,requireNotNull(captured).size)
                assertTrue(requireNotNull(captured).all { it == 0.toByte() })
            }
        }
        assertEquals(TextDraft("abc\r\n😀",true),inspect("\uFEFFabc\r\n😀"))
        assertNull(inspect("a".repeat(TextDraftPolicy.MAX_CHARS+2)))
        assertNull(inspect("abc\u0000"))
        assertNull(inspect("sensitive",cancel=true))
        assertNull(inspect("sensitive",closeFails=true))
    }
}
