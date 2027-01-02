package com.decopa.filerion.core

import java.io.IOException
import java.io.InterruptedIOException

/** Matching observed size and full SHA-256, not proof of stable identity or safe deletion. */
internal data class DuplicateGroup(val bytes: Long, val entries: List<DirectoryEntry>)
internal data class DuplicateReport(val groups: List<DuplicateGroup>, val loaded: Int,
                                    val excluded: Int, val uniqueSize: Int,
                                    val budgetSkipped: Int, val failed: Int,
                                    val hashed: Int, val reservedBytes: Long,
                                    val listingComplete: Boolean) {
    /** Row-based logical accounting of successfully hashed matching groups.
     * Distinct provider IDs may still alias the same object or allocation.
     * Never a deletion plan or a reclaimable-space estimate. */
    fun logicalSummary(): DuplicateLogicalSummary {
        var rows = 0
        var matched = 0L
        var extra = 0L
        for (group in groups) {
            val count = group.entries.size
            rows += count
            // Scan admission bounds all successful reads by MAX_READ_BYTES.
            matched += group.bytes * count
            extra += group.bytes * (count - 1)
        }
        return DuplicateLogicalSummary(rows,matched,extra)
    }
}
internal data class DuplicateLogicalSummary(val matchedRows: Int, val matchedBytes: Long,
                                            val additionalBytes: Long)

/** Current-folder only. Reserve each attempted read including one EOF probe, even on failure.
 * The trusted reader must use the supplied buffer and enforce exact length via hashExact.
 */
internal object DuplicateScan {
    const val MAX_FILE_BYTES = 32L * 1024 * 1024
    const val MAX_READ_BYTES = 128L * 1024 * 1024

    fun scan(listing: DirectoryResult.Entries,
             cancelled: () -> Boolean = { false },
             read: (DirectoryEntry, ByteArray) -> StagedCopyEvidence): DuplicateReport {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        check()
        val rows = listing.entries
        if (rows.size > DirectoryListing.MAX_ENTRIES ||
            rows.map { it.documentId }.toSet().size != rows.size) throw IOException("Invalid scan snapshot")
        val eligible = rows.filter {
            it.rawFileCandidate && it.mimeType?.let(ExportPolicy::validMime) == true &&
                it.sizeBytes != null && it.sizeBytes <= MAX_FILE_BYTES
        }
        // Admission depends only on declared lengths and the fixed budget:
        // failed reads still cost the full reservation. Plan once before
        // allocating a single scratch buffer for the admitted groups.
        var reserved = 0L
        var unique = 0
        var skipped = 0
        var capacity = 0
        val admitted = ArrayList<Pair<Long,List<DirectoryEntry>>>()
        // Small groups first: deterministic and useful with a limited read budget.
        for ((size, candidates) in eligible.groupBy { requireNotNull(it.sizeBytes) }.toSortedMap()) {
            check()
            if (candidates.size < 2) {
                unique += candidates.size
                continue
            }
            val cost = (size + 1) * candidates.size
            if (cost > MAX_READ_BYTES - reserved) {
                skipped += candidates.size
                continue
            }
            reserved += cost
            capacity = maxOf(capacity,minOf(64 * 1024L,size+1).toInt())
            admitted.add(size to candidates)
        }
        check()
        if (admitted.isEmpty())
            return DuplicateReport(emptyList(),rows.size,rows.size-eligible.size,
                unique,skipped,0,0,0L,listing.complete)
        val buffer = ByteArray(capacity)
        try {
            var failed = 0
            var hashed = 0
            val matches = ArrayList<DuplicateGroup>()
            for ((size, candidates) in admitted) {
                check()
                val hashes = LinkedHashMap<String, MutableList<DirectoryEntry>>()
                for (entry in candidates) {
                    check()
                    val evidence = try {
                        read(entry, buffer)
                    } catch (e: InterruptedIOException) {
                        throw e
                    } catch (_: IOException) {
                        failed++
                        continue
                    } // SecurityException propagates: a denied scope is not a skipped file.
                    check()
                    if (evidence.bytes != size) {
                        failed++
                        continue
                    }
                    hashed++
                    hashes.getOrPut(evidence.sha256) { ArrayList() }.add(entry)
                }
                for (group in hashes.values) if (group.size > 1)
                    matches.add(DuplicateGroup(size, group.toList()))
            }
            check()
            return DuplicateReport(matches.toList(), rows.size, rows.size - eligible.size,
                unique, skipped, failed, hashed, reserved, listing.complete)
        } finally { buffer.fill(0) }
    }
}
