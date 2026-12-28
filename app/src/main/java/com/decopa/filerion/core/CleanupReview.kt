package com.decopa.filerion.core

import java.math.BigInteger

/** Explicitly selected loaded user objects, advisory review only.
 * Neither a candidate for automatic deletion nor evidence of reclaimable space. */
internal object CleanupReview {
    enum class Status { REVIEW_ONLY, FOLDER, UNKNOWN_TYPE, UNKNOWN_SIZE, UNSAFE_NAME,
                        AMBIGUOUS_NAME, INCOMPLETE_LISTING }
    data class Row(val entry: DirectoryEntry, val status: Status)
    data class Report(val rows: List<Row>, val reviewed: Int, val excluded: Int,
                      val declaredBytes: BigInteger, val unselected: Int, val complete: Boolean)

    fun plan(snapshot: DirectoryResult.Entries, selected: List<DirectoryEntry>): Report? {
        if (snapshot.entries.size > DirectoryListing.MAX_ENTRIES ||
            selected.isEmpty() || selected.size > snapshot.entries.size) return null
        val observed = HashMap<String,DirectoryEntry>()
        val names = HashMap<String,Int>()
        for (entry in snapshot.entries) {
            if (observed.put(entry.documentId,entry) != null) return null
            val key = DestinationNamePolicy.key(entry.displayName)
            names[key] = (names[key] ?: 0) + 1
        }
        val seen = HashSet<String>()
        if (selected.any { observed[it.documentId] !== it || !seen.add(it.documentId) }) return null
        var total = BigInteger.ZERO
        var reviewed = 0
        val rows = selected.map { entry ->
            val size = entry.sizeBytes
            val status = when {
                entry.isDirectory -> Status.FOLDER
                StorageAnalysis.kindOf(entry) == null -> Status.UNKNOWN_TYPE
                size == null -> Status.UNKNOWN_SIZE
                DestinationNamePolicy.rejection(entry.displayName) != null -> Status.UNSAFE_NAME
                (names[DestinationNamePolicy.key(entry.displayName)] ?: 0) != 1 -> Status.AMBIGUOUS_NAME
                !snapshot.complete -> Status.INCOMPLETE_LISTING
                else -> Status.REVIEW_ONLY
            }
            if (status == Status.REVIEW_ONLY) {
                total = total.add(BigInteger.valueOf(requireNotNull(size)))
                reviewed++
            }
            Row(entry,status)
        }
        return Report(rows,reviewed,rows.size-reviewed,total,snapshot.entries.size-rows.size,snapshot.complete)
    }
}
