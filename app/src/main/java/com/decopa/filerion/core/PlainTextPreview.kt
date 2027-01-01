package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.Charset

data class TextPreview(val text: String, val truncated: Boolean, val sourceSha256: String? = null)

/** Bounded plain text; UTF-8 default, explicit subtitle-only legacy path.
 * No HTML interpretation, encoding guessing, execution or persistent cache. */
object PlainTextPreview {
    const val MAX_BYTES = 64 * 1024
    const val MAX_CHARS = 8192

    private val archiveTextSuffixes = setOf("txt","log","md","markdown","csv","tsv","json","xml",
        "html","htm","ini","cfg","conf","yaml","yml","properties")

    /** A filename hint, never proof of content type. */
    internal fun archiveTextName(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT) in archiveTextSuffixes

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        entry.mimeType == "text/plain" && DirectoryListing.containsUniqueRow(entry,listing)

    /** Explicit source-only mode, not a browser or an HTML parser. */
    internal fun htmlSourceEligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        entry.mimeType == "text/html" &&
            (entry.displayName.endsWith(".html",ignoreCase=true) ||
                entry.displayName.endsWith(".htm",ignoreCase=true)) &&
            FileChecksum.eligible(entry,listing)

    /** Literal source preview, never a markup renderer or structured-data evaluator. Require an
     * observed compatible name and declared MIME, then reuse the same strict
     * bounded UTF-8 reader and digest path as HTML. */
    internal fun literalSourceEligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean {
        if (htmlSourceEligible(entry,listing)) return true
        val name = entry.displayName
        val matches = when (entry.mimeType) {
            "text/markdown" -> name.endsWith(".md",ignoreCase=true) ||
                name.endsWith(".markdown",ignoreCase=true)
            "application/xml", "text/xml" -> name.endsWith(".xml",ignoreCase=true)
            "image/svg+xml" -> name.endsWith(".svg",ignoreCase=true)
            "application/json" -> name.endsWith(".json",ignoreCase=true)
            "text/csv", "application/csv" -> name.endsWith(".csv",ignoreCase=true)
            else -> false
        }
        return matches && FileChecksum.eligible(entry,listing)
    }

    fun read(open: () -> InputStream, cancelled: () -> Boolean = { false }): TextPreview =
        readObserved(open, null, cancelled)

    /** Whole observed bytes only; never label a partial display as a full
     * source digest. Plain preview and legacy subtitle callers stay unchanged. */
    internal fun readWithDigest(open: () -> InputStream, expectedBytes: Long?,
                                cancelled: () -> Boolean = { false }): TextPreview {
        val digest = StructuredPreviewDigest(open)
        val preview = readObserved(digest::open,expectedBytes,cancelled)
        return if (preview.truncated) preview else preview.copy(sourceSha256=digest.finish())
    }

    /** Explicit UTF-16 source preview. Require a BOM; no heuristic fallback
     * or change to the existing UTF-8, subtitle or draft paths. */
    internal fun readUtf16WithDigest(open: () -> InputStream, expectedBytes: Long?,
                                    cancelled: () -> Boolean): TextPreview {
        val digest = StructuredPreviewDigest(open)
        val preview = readDecoded(digest::open,expectedBytes,Charsets.UTF_8,cancelled,requireUtf16Bom=true)
        return if (preview.truncated) preview else preview.copy(sourceSha256=digest.finish())
    }

    /** A declared length is a consistency check, not a content/version proof.
     * Read one extra byte at the cap even if the provider declares less. */
    internal fun readObserved(open: () -> InputStream, expectedBytes: Long?,
                              cancelled: () -> Boolean = { false }): TextPreview =
        readDecoded(open,expectedBytes,Charsets.UTF_8,cancelled)

    /** Explicit subtitle-only compatibility path. Never auto-fallback from UTF-8. */
    internal fun readWindows1254Observed(open: () -> InputStream, expectedBytes: Long?,
                                         cancelled: () -> Boolean): TextPreview =
        readDecoded(open,expectedBytes,Charset.forName("windows-1254"),cancelled)

    /** Complete subtitle text only; caller rejects a clipped result. Separate
     * budget from the ordinary small text preview, with the same strict decoder. */
    internal fun readSubtitleComplete(open: () -> InputStream, expectedBytes: Long?,
                                      encoding: SubtitlePreview.Encoding, cancelled: () -> Boolean): TextPreview =
        readDecoded(open,expectedBytes,
            if (encoding == SubtitlePreview.Encoding.UTF8) Charsets.UTF_8 else Charset.forName("windows-1254"),
            cancelled,SubtitlePreview.MAX_PLAYBACK_BYTES,SubtitlePreview.MAX_PLAYBACK_BYTES)

    private fun readDecoded(open: () -> InputStream, expectedBytes: Long?, charset: Charset,
                            cancelled: () -> Boolean, maxBytes: Int = MAX_BYTES,
                            maxChars: Int = MAX_CHARS, requireUtf16Bom: Boolean = false): TextPreview {
        if (expectedBytes != null && expectedBytes < 0) throw IOException("Invalid preview length")
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw InterruptedIOException("Preview cancelled")
        }
        check()
        // Clamp before conversion/addition; even Long.MAX_VALUE is safe.
        // Preserve one sentinel beyond the declared size or byte limit.
        val capacity = (expectedBytes?.coerceAtMost(maxBytes.toLong())?.toInt() ?: maxBytes) + 1
        val buffer = ByteArray(capacity)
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
            val truncated = count > maxBytes
            if (charset != Charsets.UTF_8 && count >= 3 &&
                (buffer[0].toInt() and 255) == 0xef && (buffer[1].toInt() and 255) == 0xbb &&
                (buffer[2].toInt() and 255) == 0xbf) throw IOException("UTF-8 BOM in legacy text")
            val actualCharset = if (requireUtf16Bom) {
                if (count < 2) throw IOException("Missing UTF-16 BOM")
                if (count >= 4 && buffer[0] == 0xff.toByte() && buffer[1] == 0xfe.toByte() &&
                    buffer[2] == 0.toByte() && buffer[3] == 0.toByte())
                    throw IOException("Unsupported UTF-32 or NUL prefix")
                when {
                    buffer[0] == 0xff.toByte() && buffer[1] == 0xfe.toByte() -> Charsets.UTF_16LE
                    buffer[0] == 0xfe.toByte() && buffer[1] == 0xff.toByte() -> Charsets.UTF_16BE
                    else -> throw IOException("Missing UTF-16 BOM")
                }
            } else charset
            val prefix = if (requireUtf16Bom) 2 else 0
            val input = ByteBuffer.wrap(buffer, prefix, minOf(count, maxBytes)-prefix)
            val chars = CharBuffer.allocate(minOf(count, maxBytes)-prefix)
            try {
                val decoder = actualCharset.newDecoder()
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
                val start = if (!requireUtf16Bom && chars.limit() > 0 && chars.get(0) == '\uFEFF') 1 else 0
                // Check the entire decoded prefix, including characters outside the display cap.
                for (i in start until chars.limit()) {
                    val ch = chars.get(i)
                    if (ch.isISOControl() && ch != '\n' && ch != '\r' && ch != '\t')
                        throw IOException("Non-text control character")
                }
                var end = minOf(chars.limit(), start + maxChars)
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
