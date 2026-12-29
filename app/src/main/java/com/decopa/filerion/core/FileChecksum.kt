package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream

/** Integrity of exactly the observed bytes, not provenance or stable provider version. */
internal object FileChecksum {
    const val MAX_BYTES = DuplicateScan.MAX_FILE_BYTES

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        listing.entries.size <= DirectoryListing.MAX_ENTRIES &&
            listing.entries.count { it.documentId == entry.documentId } == 1 &&
            listing.entries.any { it === entry } && metadataEligible(entry)

    /** Shared metadata predicate; callers still need exact unique row admission. */
    internal fun metadataEligible(entry: DirectoryEntry): Boolean =
        !entry.isDirectory && entry.mimeType?.let(ExportPolicy::validMime) == true &&
            (entry.sizeBytes == null || entry.sizeBytes <= MAX_BYTES)

    fun read(entry: DirectoryEntry, listing: DirectoryResult.Entries,
             open: () -> InputStream, cancelled: () -> Boolean = { false }): StagedCopyEvidence =
        readObserved(entry,listing,entry.sizeBytes,open,cancelled)

    fun readObserved(entry: DirectoryEntry, listing: DirectoryResult.Entries, observedSize: Long?,
                     open: () -> InputStream, cancelled: () -> Boolean = { false }): StagedCopyEvidence {
        if (!eligible(entry,listing) || (entry.sizeBytes != null && entry.sizeBytes != observedSize) ||
            (observedSize != null && observedSize !in 0L..MAX_BYTES))
            throw IOException("Unsupported checksum request")
        // Exact-length scans need at most the known size plus one EOF probe.
        // Keep the original chunk limit for large or unknown-size sources.
        val capacity = minOf(64 * 1024L,(observedSize ?: MAX_BYTES)+1).toInt()
        val buffer = ByteArray(capacity)
        try {
            val size = observedSize
            return if (size == null) StagedCopy.hashBounded(open,MAX_BYTES,buffer,cancelled)
                else StagedCopy.hashExact(open,size,buffer,cancelled)
        } finally { buffer.fill(0) }
    }

    /** Android input filter: replace an oversized insertion with a deliberately
     * invalid marker rather than silently retaining an earlier valid digest.
     * At most 65 characters; deleting/replacing the marker is a new user edit. */
    fun overflowReplacement(remainingLength: Int, insertedLength: Int): String? {
        require(remainingLength in 0..65 && insertedLength >= 0)
        if (insertedLength <= 64 - remainingLength) return null
        return if (remainingLength <= 64) "!" else ""
    }

    /** Exactly 64 ASCII hex digits, no filename, prefix, whitespace or manifest grammar. */
    fun matches(observed: StagedCopyEvidence, expected: String): Boolean? =
        matchesDigest(observed.sha256,expected)

    /** Compare retained observation only; no file open or current-version assertion. */
    fun matchesDigest(observedSha256: String, expected: String): Boolean? {
        fun valid(value: String) = value.length == 64 && value.all {
            it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F'
        }
        if (!valid(observedSha256) || !valid(expected)) return null
        return observedSha256.equals(expected,ignoreCase=true)
    }
}
