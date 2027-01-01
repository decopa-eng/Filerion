package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.charset.Charset
import org.junit.Assert.*
import org.junit.Test

class SubtitleTimelineTest {
    private fun read(data: ByteArray,encoding: SubtitlePreview.Encoding = SubtitlePreview.Encoding.UTF8,
                     cancelled: () -> Boolean = { false }): SubtitlePreview.Timeline {
        val row = DirectoryEntry("id","clip.srt","application/x-subrip",data.size.toLong(),null)
        val listing = DirectoryResult.Entries(listOf(row),true)
        return SubtitlePreview.readTimeline(row,listing,data.size.toLong(),encoding,
            { ByteArrayInputStream(data) },cancelled)
    }
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }
    @Test fun timelineHandlesSeekExactBoundariesOverlapAndEncoding() {
        val text = "1\r\n00:00:01,000 --> 00:00:04,000\r\nTürkçe\r\n\r\n2\r\n00:00:02,000 --> 00:00:03,000\r\n<i>İkinci</i>\r\n"
        val t = read(text.toByteArray(Charset.forName("windows-1254")),SubtitlePreview.Encoding.WINDOWS1254)
        assertEquals(2,t.size)
        assertEquals("",t.textAt(999))
        assertEquals("Türkçe",t.textAt(1000))
        assertEquals("Türkçe\n<i>İkinci</i>",t.textAt(2999))
        assertEquals("Türkçe",t.textAt(3000))
        assertEquals("",t.textAt(4000))
        assertEquals("Türkçe",t.textAt(1500))
        reject { read(text.toByteArray(Charset.forName("windows-1254"))) }
        // Playback is not constrained by the old 256-cue/8192-character preview cap.
        val many = (1..300).joinToString("\n\n") { i ->
            val minute = (i/60).toString().padStart(2,'0')
            val sec = (i%60).toString().padStart(2,'0')
            "$i\n00:$minute:$sec,000 --> 00:$minute:$sec,500\n" + "x".repeat(40)
        }
        assertEquals(300,read(many.toByteArray()).size)
    }
    @Test fun timelineRejectsIncompleteOversizedMalformedOrCancelledSource() {
        val head = "1\n00:00:01,000 --> 00:00:02,000\n"
        reject { read((head+"x".repeat(513)).toByteArray()) }
        reject { read((head+"ok\n\n2\ninvalid\ntext").toByteArray()) }
        reject { read(ByteArray(SubtitlePreview.MAX_PLAYBACK_BYTES+1)) }
        reject { read((head+"ok").toByteArray(),cancelled={ true }) }
        val overlap = (1..5).joinToString("\n\n") { "$it\n00:00:01,000 --> 00:00:02,000\ntext" }
        reject { read(overlap.toByteArray()) }
    }
}
