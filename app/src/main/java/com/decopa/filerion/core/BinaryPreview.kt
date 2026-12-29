package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException

internal data class HexPreview(val text: String, val bytes: Int, val truncated: Boolean,
                               val sourceSha256: String? = null)

/** Explicit read-only prefix inspector. Never interprets file contents as
 * commands or text encoding. No arbitrary seek, edit, or version guarantee. */
internal object BinaryPreview {
    const val MAX_BYTES = 1024
    private const val HEX = "0123456789ABCDEF"

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        !entry.isDirectory && entry.mimeType != null && DirectoryListing.containsUniqueRow(entry,listing)

    fun read(open: () -> InputStream, cancelled: () -> Boolean = { false }): HexPreview =
        readObserved(open,null,cancelled)

    /** Digest the exact same bounded read, never the formatted hex or a
     * partial prefix. Preserve the existing prefix-only read contract. */
    internal fun readWithDigest(open: () -> InputStream, expectedBytes: Long?,
                                cancelled: () -> Boolean = { false }): HexPreview {
        val digest = StructuredPreviewDigest(open)
        val preview = readObserved(digest::open,expectedBytes,cancelled)
        return if (preview.truncated) preview else preview.copy(sourceSha256=digest.finish())
    }

    internal fun readObserved(open: () -> InputStream, expectedBytes: Long?,
                              cancelled: () -> Boolean = { false }): HexPreview {
        if (expectedBytes != null && expectedBytes < 0) throw IOException("Invalid binary length")
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted)
                throw InterruptedIOException("Binary preview cancelled")
        }
        check()
        // A small declared length needs only one extra byte to establish
        // a mismatch; retain the existing cap for unknown or large files.
        val capacity = (expectedBytes?.coerceAtMost(MAX_BYTES.toLong())?.toInt() ?: MAX_BYTES)+1
        val buffer = ByteArray(capacity)
        try {
            var count = 0
            open().use { input ->
                while (count < buffer.size) {
                    check()
                    val remaining = buffer.size-count
                    val n = input.read(buffer,count,remaining)
                    check()
                    if (n == -1) break
                    if (n <= 0 || n > remaining) throw IOException("Invalid stream progress")
                    count += n
                }
            }
            check()
            if (expectedBytes != null && count.toLong() != minOf(expectedBytes,buffer.size.toLong()))
                throw IOException("Binary preview length changed")
            val size = minOf(count,MAX_BYTES)
            val text = buildString(((size+15)/16)*80) {
                for (offset in 0 until size step 16) {
                    if (offset != 0) append('\n')
                    for (shift in 28 downTo 0 step 4) append(HEX[(offset ushr shift) and 15])
                    append("  ")
                    for (i in 0 until 16) {
                        val index = offset+i
                        if (index < size) {
                            val byte = buffer[index].toInt() and 255
                            append(HEX[byte ushr 4]).append(HEX[byte and 15])
                        } else append("  ")
                        append(' ')
                    }
                    append(" |")
                    for (index in offset until minOf(offset+16,size)) {
                        val byte = buffer[index].toInt() and 255
                        append(if (byte in 32..126) byte.toChar() else '.')
                    }
                    append('|')
                }
            }
            check()
            return HexPreview(text,size,count>MAX_BYTES)
        } finally { buffer.fill(0) }
    }
}
