package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class SubtitlePreviewTest {
    private val row = DirectoryEntry("srt","film.srt","application/x-subrip",null,null)
    private val listing = DirectoryResult.Entries(listOf(row),true)
    private val cue = "1\n00:00:01,000 --> 00:00:02,500\nTürkçe <b>metin</b>"
    private fun read(value: String, expected: Long? = null) =
        SubtitlePreview.readObserved(row,listing,expected,{ ByteArrayInputStream(value.toByteArray()) })
    private fun rejects(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }

    @Test fun boundedUtf8SubtitlePreviewKeepsLiteralTextAndExactRow() {
        val value = "\uFEFF"+cue.replace("\n","\r\n")+"\r\n\r\n2\r\n00:00:02,000 --> 00:00:04,000\r\nhttps://example.invalid\r\n"
        val result = read(value,value.toByteArray().size.toLong())
        assertEquals(2,result.cues)
        assertFalse(result.prefixOnly)
        assertTrue(result.text.contains("Türkçe <b>metin</b>"))
        assertTrue(result.text.contains("https://example.invalid"))
        assertFalse(result.text.contains('\r'))
        assertTrue(SubtitlePreview.eligible(row,listing))
        assertFalse(SubtitlePreview.eligible(row.copy(),listing))
        assertFalse(SubtitlePreview.eligible(row,listing.copy(entries=listOf(row,row.copy()))))
        for (invalid in listOf(row.copy(displayName="film.txt"),row.copy(mimeType="text/html"),
                               row.copy(mimeType=null),row.copy(sizeBytes=0L))) {
            assertFalse(SubtitlePreview.eligible(invalid,listing.copy(entries=listOf(invalid))))
        }
        rejects { read(cue,1L) }
        for (size in listOf(0L,FileChecksum.MAX_BYTES+1L))
            rejects { SubtitlePreview.readObserved(row,listing,size,{ error("opened") }) }
        rejects { SubtitlePreview.readObserved(row,listing,null,{ object : ByteArrayInputStream(cue.toByteArray()) {
            override fun close() { throw IOException("close failed") }
        } }) }
        rejects { SubtitlePreview.readObserved(row,listing,null,{ error("opened") },{ true }) }
    }

    @Test fun malformedOrIncompleteSubtitleDoesNotClaimWholeFileValidity() {
        for (bad in listOf("",cue.replace("1\n","2\n"),cue.replace("00:00:01","00:60:01"),
                           cue.replace("00:00:02,500","00:00:00,000"),
                           cue.replace(" --> "," -> "),cue.substringBeforeLast('\n'),
                           cue+"\n\n2\n00:00:00,000 --> 00:00:01,000\nlate",
                           cue+"\u0000")) rejects { read(bad) }
        rejects { SubtitlePreview.readObserved(row,listing,null,{ ByteArrayInputStream(
            byteArrayOf(0xc3.toByte(),0x28)) }) }
        val prefix = read(cue+"\n\n2\n00:00:03,000 --> 00:00:04,000\n"+"x".repeat(PlainTextPreview.MAX_CHARS))
        assertEquals(1,prefix.cues)
        assertTrue(prefix.prefixOnly)
        assertEquals(cue,prefix.text)
        rejects { read("x".repeat(PlainTextPreview.MAX_CHARS+1)) }
        val many = (1..300).joinToString("\n\n") { "$it\n00:00:00,000 --> 00:00:01,000\nx" }
        val bounded = read(many)
        assertTrue(bounded.prefixOnly)
        assertTrue(bounded.cues in 1..SubtitlePreview.MAX_CUES)
    }
}
