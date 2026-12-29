package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException

data class PreviewDimensions(val width: Int, val height: Int)

/** Bounded static image preview; no platform decoder dependency. */
object ImagePreviewPolicy {
    const val MAX_BYTES = 4 * 1024 * 1024
    const val MAX_SOURCE_EDGE = 16384
    const val MAX_SOURCE_PIXELS = 64L * 1024 * 1024
    const val MAX_OUTPUT_EDGE = 1024
    const val MAX_OUTPUT_BYTES = 8 * 1024 * 1024
    private val types = setOf("image/jpeg", "image/png", "image/webp")

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        entry.mimeType in types && DirectoryListing.containsUniqueRow(entry,listing) &&
            (entry.sizeBytes == null || entry.sizeBytes in 1L..MAX_BYTES.toLong())

    fun dimensions(width: Int, height: Int): PreviewDimensions {
        if (width !in 1..MAX_SOURCE_EDGE || height !in 1..MAX_SOURCE_EDGE ||
            width.toLong() * height > MAX_SOURCE_PIXELS) throw IOException("Image dimensions exceed preview bound")
        val longest = maxOf(width, height)
        if (longest <= MAX_OUTPUT_EDGE) return PreviewDimensions(width, height)
        return PreviewDimensions(
            maxOf(1, (width.toLong() * MAX_OUTPUT_EDGE / longest).toInt()),
            maxOf(1, (height.toLong() * MAX_OUTPUT_EDGE / longest).toInt()))
    }

    fun validateDecoded(width: Int, height: Int, allocationBytes: Int, target: PreviewDimensions,
                        allowQuarterTurnSwap: Boolean = false) {
        val exact = width == target.width && height == target.height
        val swapped = allowQuarterTurnSwap && width == target.height && height == target.width
        if ((!exact && !swapped) ||
            width !in 1..MAX_OUTPUT_EDGE || height !in 1..MAX_OUTPUT_EDGE ||
            allocationBytes !in 1..MAX_OUTPUT_BYTES) throw IOException("Decoded image exceeds preview bound")
    }

    fun read(open: () -> InputStream, cancelled: () -> Boolean = { false }): ByteArray =
        readObserved(open,null,cancelled)

    internal fun readObserved(open: () -> InputStream, expectedBytes: Long?,
                              cancelled: () -> Boolean = { false }): ByteArray {
        if (expectedBytes != null && expectedBytes !in 1L..MAX_BYTES.toLong())
            throw IOException("Invalid image length")
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw InterruptedIOException("Image preview cancelled")
        }
        check()
        // Known size is already range-checked. Keep a sentinel for detecting
        // excess data, but do not allocate 4 MiB for a small known-size image.
        val capacity = (expectedBytes?.toInt() ?: MAX_BYTES) + 1
        val bytes = ByteArray(capacity)
        try {
            var count = 0
            open().use { input ->
                while (count < bytes.size) {
                    check()
                    val remaining = bytes.size - count
                    val n = input.read(bytes, count, remaining)
                    check()
                    if (n == -1) break
                    if (n <= 0 || n > remaining) throw IOException("Invalid stream progress")
                    count += n
                }
            }
            check()
            if (count == 0 || count > MAX_BYTES) throw IOException("Image payload outside preview bound")
            if (expectedBytes != null && count.toLong() != expectedBytes)
                throw IOException("Image preview length changed")
            return bytes.copyOf(count)
        } finally { bytes.fill(0) }
    }
}
