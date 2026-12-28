package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream

/** Interpret only a user-selected manifest, never resolve part names or grant
 * authority. The manifest is an integrity claim, not authenticated provenance. */
internal object SplitManifestImport {
    private const val MAX = SplitMerge.MAX_MANIFEST_CHARS

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        FileChecksum.eligible(entry,listing) &&
            entry.displayName.endsWith(".parts",ignoreCase=true) &&
            (entry.sizeBytes == null || entry.sizeBytes in 1L..MAX.toLong())

    fun readObserved(entry: DirectoryEntry, listing: DirectoryResult.Entries,
                     observedSize: Long?, open: () -> InputStream,
                     cancelled: () -> Boolean = { false }): SplitMerge.Manifest {
        if (!eligible(entry,listing) ||
            (entry.sizeBytes != null && entry.sizeBytes != observedSize) ||
            (observedSize != null && observedSize !in 1L..MAX.toLong()))
            throw IOException("Unsupported manifest observation")
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        val bytes = ByteArray(MAX+1)
        try {
            check()
            var size = 0
            open().use { input ->
                while (size < bytes.size) {
                    check()
                    val remaining = bytes.size-size
                    val n = input.read(bytes,size,remaining)
                    check()
                    if (n == -1) break
                    if (n !in 1..remaining) throw IOException("Invalid manifest stream")
                    size += n
                }
            }
            check()
            if (size !in 1..MAX || (observedSize != null && size.toLong() != observedSize))
                throw IOException("Manifest length mismatch")
            if ((0 until size).any { bytes[it].toInt() != 10 && bytes[it].toInt() !in 32..126 })
                throw IOException("Manifest is not canonical ASCII")
            val text = String(bytes,0,size,Charsets.US_ASCII)
            val manifest = SplitMerge.decode(text)
            if (SplitMerge.encode(manifest) != text) throw IOException("Noncanonical manifest")
            check()
            return manifest
        } finally { bytes.fill(0) }
    }
}
