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
        assertEquals(SubtitlePreview.Encoding.UTF8,result.encoding)
        assertFalse(result.prefixOnly)
        val legacyText = "1\n00:00:01,000 --> 00:00:02,500\nTürkçe: ğüşİıöç <b>metin</b>"
        val legacyBytes = legacyText.toByteArray(java.nio.charset.Charset.forName("windows-1254"))
        fun legacy(bytes: ByteArray, size: Long? = bytes.size.toLong()) =
            SubtitlePreview.readWithEncoding(row,listing,size,SubtitlePreview.Encoding.WINDOWS1254,
                { ByteArrayInputStream(bytes) })
        val legacyResult = legacy(legacyBytes)
        assertEquals(SubtitlePreview.Encoding.WINDOWS1254,legacyResult.encoding)
        assertEquals(legacyText,legacyResult.text)
        assertFalse(legacyResult.prefixOnly)
        rejects { SubtitlePreview.readObserved(row,listing,legacyBytes.size.toLong(),
            { ByteArrayInputStream(legacyBytes) }) }
        rejects { legacy(("\uFEFF"+cue).toByteArray()) }
        rejects { legacy(legacyBytes+byteArrayOf(0)) }
        rejects { legacy(legacyBytes,legacyBytes.size.toLong()+1) }
        val legacyPrefix = legacy((legacyText+"\n\n2\n00:00:03,000 --> 00:00:04,000\n"+
            "ş".repeat(PlainTextPreview.MAX_CHARS)).toByteArray(java.nio.charset.Charset.forName("windows-1254")))
        assertEquals(1,legacyPrefix.cues)
        assertEquals(legacyText,legacyPrefix.text)
        assertTrue(legacyPrefix.prefixOnly)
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
                           cue+"\n2\n00:00:03,000 --> 00:00:04,000\nmissing separator",
                           cue+"\u0000")) rejects { read(bad) }
        val literalNumber = read(cue+"\n42\nordinary text")
        assertEquals(1,literalNumber.cues)
        assertTrue(literalNumber.text.endsWith("42\nordinary text"))
        rejects { SubtitlePreview.readObserved(row,listing,null,{ ByteArrayInputStream(
            byteArrayOf(0xc3.toByte(),0x28)) }) }
        val prefix = read(cue+"\n\n2\n00:00:03,000 --> 00:00:04,000\n"+"x".repeat(PlainTextPreview.MAX_CHARS))
        assertEquals(1,prefix.cues)
        assertTrue(prefix.prefixOnly)
        assertEquals(cue,prefix.text)
        val spaced = read(cue+"\n \t\n2\n00:00:03,000 --> 00:00:04,000\n"+
            "x".repeat(PlainTextPreview.MAX_CHARS))
        assertEquals(cue,spaced.text)
        assertTrue(spaced.prefixOnly)
        // A truncated CR at the cap cannot establish a complete blank line.
        val head = "1\n00:00:01,000 --> 00:00:02,500\n"
        val edge = head+"x".repeat(PlainTextPreview.MAX_CHARS-head.length-2)+"\n\r"
        rejects { read(edge+"\n2\n00:00:03,000 --> 00:00:04,000\ny") }
        rejects { read("x".repeat(PlainTextPreview.MAX_CHARS+1)) }
        val many = (1..300).joinToString("\n\n") { "$it\n00:00:00,000 --> 00:00:01,000\nx" }
        val bounded = read(many)
        assertTrue(bounded.prefixOnly)
        assertTrue(bounded.cues in 1..SubtitlePreview.MAX_CUES)
    }
}
