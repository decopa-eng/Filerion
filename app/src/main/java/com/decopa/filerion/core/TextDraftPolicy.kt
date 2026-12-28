package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

internal data class DraftStats(val chars: Int, val bytes: Int, val lines: Int, val changed: Boolean)
internal data class TextDraft(val original: String, val bom: Boolean) {
    fun check(candidate: String): DraftStats =
        TextDraftPolicy.check(candidate, bom, candidate != original)
}

/** Complete, bounded UTF-8 document; never a lossy preview or write authorization. */
internal object TextDraftPolicy {
    const val MAX_BYTES = 64 * 1024
    const val MAX_CHARS = 16384
    private val supported = setOf("text/plain", "text/markdown", "text/csv",
        "text/css", "text/javascript", "application/javascript", "application/json",
        "application/xml", "text/xml", "text/x-python", "text/x-kotlin", "text/x-java")

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        listing.entries.any { it === entry } && entry.mimeType in supported &&
            (entry.sizeBytes == null || entry.sizeBytes <= MAX_BYTES)

    private fun reject(reason: String): Nothing = throw IOException(reason)

    private fun validate(text: String) {
        if (text.length > MAX_CHARS) reject("Draft character limit")
        for (ch in text) {
            if (ch == '\n' || ch == '\r' || ch == '\t') continue
            if (ch.isISOControl() || ch == '\uFEFF' ||
                ch in '\u202a'..'\u202e' || ch in '\u2066'..'\u2069' ||
                ch == '\u200e' || ch == '\u200f' || ch == '\u061c' ||
                ch == '\u2028' || ch == '\u2029') reject("Unsupported text control")
        }
    }

    fun check(text: String, bom: Boolean, changed: Boolean): DraftStats {
        validate(text)
        val encoded = Charsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .encode(CharBuffer.wrap(text))
        val bytes = encoded.remaining() + if (bom) 3 else 0
        if (bytes > MAX_BYTES) reject("Draft byte limit")
        var lines = 1
        for (i in text.indices) {
            if (text[i] == '\r' || (text[i] == '\n' && (i == 0 || text[i-1] != '\r'))) lines++
        }
        return DraftStats(text.length, bytes, lines, changed)
    }

    fun read(open: () -> InputStream, expectedBytes: Long?,
             cancelled: () -> Boolean = { false }): TextDraft {
        if (expectedBytes != null && expectedBytes !in 0L..MAX_BYTES.toLong()) reject("Draft byte limit")
        fun checkCancellation() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw InterruptedIOException("Draft cancelled")
        }
        checkCancellation()
        val buffer = ByteArray(MAX_BYTES + 1)
        var size = 0
        open().use { stream ->
            while (size < buffer.size) {
                checkCancellation()
                val remaining = buffer.size - size
                val n = stream.read(buffer, size, remaining)
                checkCancellation()
                if (n == -1) break
                if (n <= 0 || n > remaining) reject("Invalid draft stream progress")
                size += n
            }
        }
        if (size > MAX_BYTES || (expectedBytes != null && size.toLong() != expectedBytes))
            reject("Draft size mismatch or limit")
        val raw = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(buffer,0,size)).toString()
        val bom = raw.startsWith('\uFEFF')
        val original = if (bom) raw.substring(1) else raw
        check(original, bom, false)
        checkCancellation()
        return TextDraft(original, bom)
    }
}

/** Dialog-local literal replacement. Never writes a file, evaluates a regex or executes code. */
internal class DraftReplaceSession(private val draft: TextDraft) {
    data class Review(val matches: Int, val first: Int, val end: Int,
                      val bytes: Int, val excerpt: String)
    private data class Plan(val before: String, val after: String)
    private var pending: Plan? = null
    private var undo: Plan? = null
    val canApply: Boolean get() = pending != null
    val canUndo: Boolean get() = undo != null

    fun invalidatePreview() { pending = null }
    fun edited() { pending = null; undo = null }

    fun preview(input: String, find: String, replacement: String): Review {
        pending = null
        draft.check(input)
        if (find.isEmpty() || find.length > MAX_TERM || replacement.length > MAX_TERM)
            throw IOException("Invalid literal term length")
        draft.check(find)
        draft.check(replacement)
        val out = StringBuilder(input.length)
        var cursor = 0
        var count = 0
        var first = -1
        while (true) {
            val next = input.indexOf(find,cursor)
            if (next < 0) break
            if (out.length + (next-cursor) + replacement.length > TextDraftPolicy.MAX_CHARS)
                throw IOException("Replacement exceeds draft limit")
            if (first < 0) first = next
            out.append(input,cursor,next).append(replacement)
            cursor = next + find.length
            count++
        }
        if (out.length + (input.length-cursor) > TextDraftPolicy.MAX_CHARS)
            throw IOException("Replacement exceeds draft limit")
        out.append(input,cursor,input.length)
        val output = out.toString()
        val stats = draft.check(output)
        if (output != input) pending = Plan(input,output)
        var start = maxOf(0,first-40)
        if (start > 0 && start < output.length && Character.isLowSurrogate(output[start])) start--
        var end = minOf(output.length,start+240)
        if (end > start && end < output.length && Character.isHighSurrogate(output[end-1])) end--
        val excerpt = if (first < 0) "" else
            (if (start > 0) "…" else "") + output.substring(start,end) +
                (if (end < output.length) "…" else "")
        return Review(count,first,if (first < 0) -1 else first+find.length,stats.bytes,excerpt)
    }

    fun apply(current: String): String? {
        val plan = pending.also { pending = null } ?: return null
        if (current != plan.before) { undo = null; return null }
        undo = plan
        return plan.after
    }

    fun undo(current: String): String? {
        pending = null
        val plan = undo.also { undo = null } ?: return null
        return if (current == plan.after) plan.before else null
    }

    companion object { const val MAX_TERM = 256 }
}
