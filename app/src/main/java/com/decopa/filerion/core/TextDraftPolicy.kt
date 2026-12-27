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
