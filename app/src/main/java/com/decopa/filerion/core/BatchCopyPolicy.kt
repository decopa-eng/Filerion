package com.decopa.filerion.core

/** Advisory snapshot preview only; no execution, write permission or reservation. */
internal enum class BatchCopyStatus {
    AVAILABLE_IN_SNAPSHOT, UNSUPPORTED_SOURCE, UNKNOWN_SIZE, SOURCE_ALIAS,
    TARGET_CONFLICT, BATCH_CONFLICT, TARGET_INCOMPLETE
}
internal data class BatchCopyRow(val source: DirectoryEntry, val status: BatchCopyStatus)
internal data class BatchCopyPreview(val rows: List<BatchCopyRow>, val availableBytes: Long,
                                     val withinBudget: Boolean)
internal object BatchCopyPolicy {
    const val MAX_TOTAL_BYTES = 128L * 1024 * 1024

    fun plan(source: DirectoryResult.Entries, selected: List<DirectoryEntry>,
             target: DirectoryResult.Entries, sameAuthority: Boolean): BatchCopyPreview? {
        if (source.entries.size > DirectoryListing.MAX_ENTRIES ||
            target.entries.size > DirectoryListing.MAX_ENTRIES ||
            selected.isEmpty() || selected.size > source.entries.size) return null
        val sourceById = source.entries.associateBy { it.documentId }
        val targetById = target.entries.associateBy { it.documentId }
        if (sourceById.size != source.entries.size || targetById.size != target.entries.size ||
            selected.map { it.documentId }.toSet().size != selected.size ||
            selected.any { sourceById[it.documentId] !== it }) return null
        val occupied = target.entries.mapTo(HashSet()) { DestinationNamePolicy.key(it.displayName) }
        val keys = selected.map { DestinationNamePolicy.key(it.displayName) }
        val counts = keys.groupingBy { it }.eachCount()
        var total = 0L
        val rows = selected.mapIndexed { index, entry ->
            val key = keys[index]
            val status = when {
                !ExportPolicy.eligible(entry, source) -> BatchCopyStatus.UNSUPPORTED_SOURCE
                sameAuthority && entry.documentId in targetById -> BatchCopyStatus.SOURCE_ALIAS
                key in occupied -> BatchCopyStatus.TARGET_CONFLICT
                (counts[key] ?: 0) > 1 -> BatchCopyStatus.BATCH_CONFLICT
                !target.complete -> BatchCopyStatus.TARGET_INCOMPLETE
                entry.sizeBytes == null -> BatchCopyStatus.UNKNOWN_SIZE
                else -> {
                    total += entry.sizeBytes
                    BatchCopyStatus.AVAILABLE_IN_SNAPSHOT
                }
            }
            BatchCopyRow(entry, status)
        }
        return BatchCopyPreview(rows, total, total <= MAX_TOTAL_BYTES)
    }
}
