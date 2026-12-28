package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

data class TextPreview(val text: String, val truncated: Boolean)

/** Bounded UTF-8 plain text only; no HTML, sniffing, execution or persistent cache. */
object PlainTextPreview {
    const val MAX_BYTES = 64 * 1024
    const val MAX_CHARS = 8192

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        entry.mimeType == "text/plain" && listing.entries.any { it === entry }

    fun read(open: () -> InputStream, cancelled: () -> Boolean = { false }): TextPreview =
        readObserved(open, null, cancelled)

    /** A declared length is a consistency check, not a content/version proof.
     * Read one extra byte at the cap even if the provider declares less. */
    internal fun readObserved(open: () -> InputStream, expectedBytes: Long?,
                              cancelled: () -> Boolean = { false }): TextPreview {
        if (expectedBytes != null && expectedBytes < 0) throw IOException("Invalid preview length")
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw InterruptedIOException("Preview cancelled")
        }
        check()
        val buffer = ByteArray(MAX_BYTES + 1)
        try {
            var count = 0
            open().use { input ->
                while (count < buffer.size) {
                    check()
                    val remaining = buffer.size - count
                    val n = input.read(buffer, count, remaining)
                    check()
                    if (n == -1) break
                    if (n <= 0 || n > remaining) throw IOException("Invalid stream progress")
                    count += n
                }
            }
            check()
            if (expectedBytes != null && count.toLong() != minOf(expectedBytes, buffer.size.toLong()))
                throw IOException("Preview length changed")
            val truncated = count > MAX_BYTES
            val input = ByteBuffer.wrap(buffer, 0, minOf(count, MAX_BYTES))
            val chars = CharBuffer.allocate(minOf(count, MAX_BYTES))
            try {
                val decoder = Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                val decoded = decoder.decode(input, chars, !truncated)
                if (decoded.isError) decoded.throwException()
                if (decoded.isOverflow) throw IOException("Unexpected decode overflow")
                if (!truncated) {
                    val flushed = decoder.flush(chars)
                    if (flushed.isError) flushed.throwException()
                    if (flushed.isOverflow) throw IOException("Unexpected decode overflow")
                }
                chars.flip()
                val start = if (chars.limit() > 0 && chars.get(0) == '\uFEFF') 1 else 0
                // Check the entire decoded prefix, including characters outside the display cap.
                for (i in start until chars.limit()) {
                    val ch = chars.get(i)
                    if (ch.isISOControl() && ch != '\n' && ch != '\r' && ch != '\t')
                        throw IOException("Non-text control character")
                }
                var end = minOf(chars.limit(), start + MAX_CHARS)
                if (end < chars.limit() && end > start && chars.get(end - 1).isHighSurrogate()) end--
                val safe = buildString(end - start) {
                    for (i in start until end) {
                        val ch = chars.get(i)
                        append(if (ch == '\n' || ch == '\r' || ch == '\t') ch else DisplayLabel.safeChar(ch))
                    }
                }
                check()
                return TextPreview(safe, truncated || end < chars.limit())
            } finally { chars.array().fill('\u0000') }
        } finally { buffer.fill(0) }
    }
}
