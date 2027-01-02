package com.decopa.filerion.core

import java.math.BigInteger
import java.util.Locale
import java.util.PriorityQueue

internal enum class StorageKind { IMAGE, VIDEO, AUDIO, ARCHIVE, DOCUMENT, APPLICATION, OTHER }
internal data class StorageBucket(val kind: StorageKind, val files: Int, val unknownSizes: Int,
                                  val knownBytes: BigInteger)
internal data class StorageReport(val loaded: Int, val folders: Int, val unknownKind: Int,
                                 val files: Int, val unknownSizes: Int, val emptyFiles: Int,
                                 val knownBytes: BigInteger, val buckets: List<StorageBucket>,
                                 val largest: List<DirectoryEntry>, val complete: Boolean)

/** Immediate loaded metadata only. No provider reads, filename inference, disk usage or deletion. */
internal object StorageAnalysis {
    const val MAX_LARGEST = 10
    private val archive = setOf("application/zip", "application/x-zip-compressed",
        "application/x-7z-compressed", "application/vnd.rar", "application/x-rar-compressed",
        "application/x-tar", "application/gzip", "application/x-gzip", "application/x-bzip2",
        "application/x-xz", "application/zstd")
    private val document = setOf("application/pdf", "application/json", "application/xml",
        "application/msword", "application/rtf", "application/javascript",
        "application/vnd.ms-excel", "application/vnd.ms-powerpoint")
    private fun classify(mime: String): StorageKind = when {
        mime.startsWith("image/") -> StorageKind.IMAGE
        mime.startsWith("video/") -> StorageKind.VIDEO
        mime.startsWith("audio/") -> StorageKind.AUDIO
        mime in archive -> StorageKind.ARCHIVE
        mime == "application/vnd.android.package-archive" -> StorageKind.APPLICATION
        mime.startsWith("text/") || mime in document ||
            mime.startsWith("application/vnd.openxmlformats-officedocument.") ||
            mime.startsWith("application/vnd.oasis.opendocument.") -> StorageKind.DOCUMENT
        else -> StorageKind.OTHER
    }

    /** Shared classification for analysis and presentation filtering.
     * A directory or invalid/unknown provider MIME is not a known file type. */
    internal fun kindOf(entry: DirectoryEntry): StorageKind? {
        if (!entry.rawFileCandidate) return null
        val mime = entry.mimeType ?: return null
        if (!ExportPolicy.validMime(mime)) return null
        return classify(mime.lowercase(Locale.ROOT))
    }

    fun analyze(listing: DirectoryResult.Entries): StorageReport? {
        val rows = listing.entries
        if (rows.size > DirectoryListing.MAX_ENTRIES) return null
        val seen = HashSet<String>()
        val counts = IntArray(StorageKind.entries.size)
        val missing = IntArray(StorageKind.entries.size)
        val sizes = Array(StorageKind.entries.size) { BigInteger.ZERO }
        // The report only displays ten positive-sized files. Keep the
        // worst retained candidate at the heap head; never sort all rows.
        val order = compareByDescending<DirectoryEntry> { requireNotNull(it.sizeBytes) }
            .thenBy { it.documentId }
        val top = PriorityQueue<DirectoryEntry>(MAX_LARGEST,order.reversed())
        var folders = 0
        var unknown = 0
        var empty = 0
        for (entry in rows) {
            if (!seen.add(entry.documentId)) return null
            if (entry.isDirectory) {
                folders++
                continue
            }
            val kind = kindOf(entry)
            if (kind == null) {
                unknown++
                continue
            }
            val index = kind.ordinal
            counts[index]++
            val size = entry.sizeBytes
            if (size == null) missing[index]++
            else {
                sizes[index] = sizes[index].add(BigInteger.valueOf(size))
                if (size == 0L) empty++
                else if (top.size < MAX_LARGEST) top.add(entry)
                else if (order.compare(entry,requireNotNull(top.peek())) < 0) {
                    top.remove()
                    top.add(entry)
                }
            }
        }
        val buckets = StorageKind.entries.map { kind ->
            val i = kind.ordinal
            StorageBucket(kind, counts[i], missing[i], sizes[i])
        }.filter { it.files != 0 }
        val largest = top.sortedWith(order)
        return StorageReport(rows.size, folders, unknown, counts.sum(), missing.sum(), empty,
            sizes.fold(BigInteger.ZERO) { total, value -> total.add(value) },
            buckets, largest, listing.complete)
    }
}
