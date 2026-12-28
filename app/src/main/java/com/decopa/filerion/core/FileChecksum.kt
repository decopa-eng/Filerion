package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream

/** Integrity of exactly the observed bytes, not provenance or stable provider version. */
internal object FileChecksum {
    const val MAX_BYTES = DuplicateScan.MAX_FILE_BYTES

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        listing.entries.size <= DirectoryListing.MAX_ENTRIES &&
            listing.entries.count { it.documentId == entry.documentId } == 1 &&
            listing.entries.any { it === entry } &&
            !entry.isDirectory && entry.mimeType?.let(ExportPolicy::validMime) == true &&
            entry.sizeBytes != null && entry.sizeBytes <= MAX_BYTES

    fun read(entry: DirectoryEntry, listing: DirectoryResult.Entries,
             open: () -> InputStream, cancelled: () -> Boolean = { false }): StagedCopyEvidence {
        if (!eligible(entry,listing)) throw IOException("Unsupported checksum request")
        val buffer = ByteArray(64 * 1024)
        try {
            return StagedCopy.hashExact(open,requireNotNull(entry.sizeBytes),buffer,cancelled)
        } finally { buffer.fill(0) }
    }

    /** Exactly 64 ASCII hex digits, no filename, prefix, whitespace or manifest grammar. */
    fun matches(observed: StagedCopyEvidence, expected: String): Boolean? {
        if (expected.length != 64 || expected.any { it !in '0'..'9' &&
                it !in 'a'..'f' && it !in 'A'..'F' }) return null
        return observed.sha256.equals(expected,ignoreCase=true)
    }
}
