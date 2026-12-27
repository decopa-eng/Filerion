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

    fun read(open: () -> InputStream, cancelled: () -> Boolean = { false }): TextPreview {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw InterruptedIOException("Preview cancelled")
        }
        check()
        val buffer = ByteArray(MAX_BYTES + 1)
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
        val truncated = count > MAX_BYTES
        val input = ByteBuffer.wrap(buffer, 0, minOf(count, MAX_BYTES))
        val chars = CharBuffer.allocate(minOf(count, MAX_BYTES))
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
        val raw = chars.toString().removePrefix("\uFEFF")
        if (raw.any { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' }) {
            throw IOException("Non-text control character")
        }
        var end = minOf(raw.length, MAX_CHARS)
        if (end < raw.length && end > 0 && raw[end - 1].isHighSurrogate()) end--
        val safe = buildString(end) {
            for (i in 0 until end) {
                val ch = raw[i]
                append(if (ch == '\n' || ch == '\r' || ch == '\t') ch else DisplayLabel.safe(ch.toString()))
            }
        }
        check()
        return TextPreview(safe, truncated || end < raw.length)
    }
}
