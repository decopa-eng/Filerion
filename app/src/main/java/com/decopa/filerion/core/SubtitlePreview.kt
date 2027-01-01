package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream

/** Explicit local SubRip subset. Preview and bounded complete playback timeline;
 * no active markup, track discovery, external fetch, encoding guessing or persistence. */
internal object SubtitlePreview {
    const val MAX_CUES = 256
    const val MAX_PLAYBACK_BYTES = 512 * 1024
    const val MAX_PLAYBACK_CUES = 4096
    private const val MAX_CUE_CHARS = 512
    private const val MAX_OVERLAP = 4
    data class Cue(val start: Long,val end: Long,val text: String)

    class Timeline internal constructor(private val cues: List<Cue>,val encoding: Encoding) {
        val size: Int get() = cues.size
        private val maxEnds = LongArray(cues.size).apply {
            var latest = 0L
            for (i in cues.indices) {
                latest = maxOf(latest,cues[i].end)
                this[i] = latest
            }
        }
        /** Inclusive start, exclusive end; no stale cue after a seek. */
        fun textAt(position: Long): String {
            if (position < 0 || cues.isEmpty()) return ""
            var lo = 0
            var hi = cues.size
            while (lo < hi) {
                val mid = (lo+hi)/2
                if (cues[mid].start <= position) lo = mid+1 else hi = mid
            }
            val matches = ArrayList<String>(MAX_OVERLAP)
            var i = lo-1
            while (i >= 0 && maxEnds[i] > position) {
                val cue = cues[i]
                if (position < cue.end) matches.add(cue.text)
                i--
            }
            return matches.asReversed().joinToString("\n")
        }
    }
    private val mimes = setOf("application/x-subrip","text/srt","text/plain","application/octet-stream")
    enum class Encoding { UTF8, WINDOWS1254 }
    data class Observation(val cues: Int, val text: String, val prefixOnly: Boolean,
                           val encoding: Encoding)

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        entry.displayName.endsWith(".srt",ignoreCase=true) && entry.mimeType in mimes &&
            FileChecksum.eligible(entry,listing) && entry.sizeBytes != 0L

    fun playbackEligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        eligible(entry,listing) && (entry.sizeBytes == null || entry.sizeBytes in 1L..MAX_PLAYBACK_BYTES.toLong())

    fun readTimeline(entry: DirectoryEntry, listing: DirectoryResult.Entries, observedSize: Long?,
                     encoding: Encoding, open: () -> InputStream, cancelled: () -> Boolean): Timeline {
        if (!playbackEligible(entry,listing) || (entry.sizeBytes != null && entry.sizeBytes != observedSize) ||
            (observedSize != null && observedSize !in 1L..MAX_PLAYBACK_BYTES.toLong()))
            throw IOException("Unsupported subtitle timeline")
        val preview = PlainTextPreview.readSubtitleComplete(open,observedSize,encoding,cancelled)
        if (preview.truncated) throw IOException("Incomplete subtitle source")
        val cues = ArrayList<Cue>()
        val activeEnds = java.util.PriorityQueue<Long>()
        val parsed = parse(preview,encoding,cancelled,MAX_PLAYBACK_CUES) { cue ->
            if (cue.text.length > MAX_CUE_CHARS || cue.end > AudioPreviewPolicy.MAX_DURATION_MS)
                throw IOException("Subtitle cue outside playback bound")
            while (activeEnds.isNotEmpty() && activeEnds.peek() <= cue.start) activeEnds.remove()
            if (activeEnds.size >= MAX_OVERLAP) throw IOException("Too many overlapping cues")
            activeEnds.add(cue.end)
            cues.add(cue)
        }
        if (parsed.prefixOnly) throw IOException("Incomplete subtitle timeline")
        return Timeline(cues.toList(),encoding)
    }

    fun readObserved(entry: DirectoryEntry, listing: DirectoryResult.Entries, observedSize: Long?,
                     open: () -> InputStream, cancelled: () -> Boolean = { false }): Observation =
        readWithEncoding(entry,listing,observedSize,Encoding.UTF8,open,cancelled)

    fun readWithEncoding(entry: DirectoryEntry, listing: DirectoryResult.Entries, observedSize: Long?,
                         encoding: Encoding, open: () -> InputStream,
                         cancelled: () -> Boolean = { false }): Observation {
        if (!eligible(entry,listing) || (entry.sizeBytes != null && entry.sizeBytes != observedSize) ||
            (observedSize != null && observedSize !in 1L..FileChecksum.MAX_BYTES))
            throw IOException("Unsupported subtitle request")
        val preview = when (encoding) {
            Encoding.UTF8 -> PlainTextPreview.readObserved(open,observedSize,cancelled)
            Encoding.WINDOWS1254 -> PlainTextPreview.readWindows1254Observed(open,observedSize,cancelled)
        }
        return parse(preview,encoding,cancelled)
    }

    private fun time(text: String, offset: Int): Long {
        fun number(start: Int, count: Int): Int {
            var value = 0
            for (i in start until start+count) {
                val c = text[offset+i]
                if (c !in '0'..'9') throw IOException("Invalid subtitle time")
                value = value*10+(c-'0')
            }
            return value
        }
        if (text[offset+2] != ':' || text[offset+5] != ':' || text[offset+8] != ',')
            throw IOException("Invalid subtitle time")
        val hours = number(0,2)
        val minutes = number(3,2)
        val seconds = number(6,2)
        if (minutes >= 60 || seconds >= 60) throw IOException("Invalid subtitle time")
        return ((hours*60L+minutes)*60+seconds)*1000+number(9,3)
    }

    private fun parse(preview: TextPreview, encoding: Encoding, cancelled: () -> Boolean,
                      maxCues: Int = MAX_CUES, onCue: ((Cue) -> Unit)? = null): Observation {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        check()
        // Drop a trailing CR on a clipped prefix: it may be half of CRLF.
        val observed = if (preview.truncated && preview.text.endsWith('\r'))
            preview.text.dropLast(1) else preview.text
        val normalized = observed.replace("\r\n","\n").replace('\r','\n')
        // Only a fully terminated blank line proves the preceding cue is
        // complete. A clipped line that merely starts with whitespace is not
        // a separator. Match the parser's whitespace-only separator rule.
        val input = if (preview.truncated) {
            var lineStart = 0
            var boundary = -1
            for (i in normalized.indices) {
                if (normalized[i] == '\n') {
                    if ((lineStart until i).all { normalized[it].isWhitespace() })
                        boundary = lineStart
                    lineStart = i+1
                }
            }
            if (boundary <= 0) throw IOException("No complete subtitle cue in prefix")
            normalized.substring(0,boundary)
        } else normalized
        val lines = input.split('\n')
        val output = StringBuilder(input.length)
        var cursor = 0
        var count = 0
        var lastStart = -1L
        fun blanks() { while (cursor < lines.size && lines[cursor].isBlank()) cursor++ }
        blanks()
        while (cursor < lines.size) {
            check()
            if (count == maxCues) return Observation(count,output.toString(),true,encoding)
            val index = lines[cursor++]
            if (index != (count+1).toString() || cursor >= lines.size)
                throw IOException("Unsupported subtitle sequence")
            val timing = lines[cursor++]
            if (timing.length != 29 || timing.substring(12,17) != " --> ")
                throw IOException("Unsupported subtitle timing")
            val start = time(timing,0)
            val end = time(timing,17)
            if (start < lastStart || end <= start) throw IOException("Unsupported subtitle interval")
            val bodyStart = cursor
            while (cursor < lines.size && !lines[cursor].isBlank()) {
                // Reject ambiguous nested cue headers rather than treating a
                // missing blank separator as ordinary subtitle dialogue.
                val line = lines[cursor]
                if (line.isNotEmpty() && line.all { it in '0'..'9' } &&
                    cursor+1 < lines.size && lines[cursor+1].let {
                        it.length == 29 && it.regionMatches(12," --> ",0,5)
                    }) throw IOException("Missing subtitle separator")
                cursor++
            }
            if (cursor == bodyStart) throw IOException("Missing subtitle text")
            onCue?.invoke(Cue(start,end,lines.subList(bodyStart,cursor).joinToString("\n")))
            if (count > 0) output.append("\n\n")
            output.append(index).append('\n').append(timing)
            for (i in bodyStart until cursor) output.append('\n').append(lines[i])
            count++
            lastStart = start
            blanks()
        }
        check()
        if (count == 0) throw IOException("No subtitle cues")
        return Observation(count,output.toString(),preview.truncated,encoding)
    }
}
