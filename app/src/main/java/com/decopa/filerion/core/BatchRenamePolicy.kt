package com.decopa.filerion.core

/** Advisory same-folder name mapping only. No mutation or provider capability. */
internal enum class BatchRenameStatus {
    UNCHANGED, INVALID_NAME, UNSUPPORTED_SOURCE, SAME_KEY,
    EXISTING_CONFLICT, BATCH_CONFLICT, INCOMPLETE, AVAILABLE_IN_SNAPSHOT
}
internal data class BatchRenameRow(val source: DirectoryEntry, val proposed: String?,
                                   val status: BatchRenameStatus)
internal object BatchRenamePolicy {
    const val MAX_TERM = 128

    /** Bounded literal replacement, no regex. Null means output exceeds the portable limit. */
    private fun propose(name: String, find: String, replacement: String): String? {
        val out = StringBuilder(minOf(name.length, DestinationNamePolicy.MAX_UTF8_BYTES))
        var cursor = 0
        while (true) {
            val next = name.indexOf(find,cursor)
            if (next < 0) break
            if (out.length + next-cursor + replacement.length > DestinationNamePolicy.MAX_UTF8_BYTES)
                return null
            out.append(name,cursor,next).append(replacement)
            cursor = next + find.length
        }
        if (out.length + name.length-cursor > DestinationNamePolicy.MAX_UTF8_BYTES) return null
        return out.append(name,cursor,name.length).toString()
    }

    fun plan(listing: DirectoryResult.Entries, selected: List<DirectoryEntry>,
             find: String, replacement: String): List<BatchRenameRow>? {
        if (find.isEmpty() || find.length > MAX_TERM || replacement.length > MAX_TERM ||
            listing.entries.size > DirectoryListing.MAX_ENTRIES || selected.isEmpty() ||
            selected.size > listing.entries.size) return null
        val byId = listing.entries.associateBy { it.documentId }
        if (byId.size != listing.entries.size ||
            selected.map { it.documentId }.toSet().size != selected.size ||
            selected.any { byId[it.documentId] !== it }) return null
        val occupied = listing.entries.groupingBy { DestinationNamePolicy.key(it.displayName) }.eachCount()
        // Stable mapping regardless of screen sort or device locale; IDs are not displayed.
        val rows = selected.sortedBy { it.documentId }.map { entry ->
            val mime = entry.mimeType
            if (entry.isDirectory || mime == null || !ExportPolicy.validMime(mime))
                BatchRenameRow(entry,null,BatchRenameStatus.UNSUPPORTED_SOURCE)
            else if (!entry.displayName.contains(find))
                BatchRenameRow(entry,entry.displayName,BatchRenameStatus.UNCHANGED)
            else {
                val name = propose(entry.displayName,find,replacement)
                val status = when {
                    name == null || DestinationNamePolicy.rejection(name) != null -> BatchRenameStatus.INVALID_NAME
                    name == entry.displayName -> BatchRenameStatus.UNCHANGED
                    DestinationNamePolicy.key(name) == DestinationNamePolicy.key(entry.displayName) ->
                        BatchRenameStatus.SAME_KEY
                    DestinationNamePolicy.key(name) in occupied -> BatchRenameStatus.EXISTING_CONFLICT
                    else -> BatchRenameStatus.AVAILABLE_IN_SNAPSHOT
                }
                BatchRenameRow(entry,name,status)
            }
        }
        // Include every valid changed proposal, including ones already blocked by an old name.
        val counts = rows.filter { it.proposed != null &&
            it.status != BatchRenameStatus.UNCHANGED && it.status != BatchRenameStatus.INVALID_NAME }
            .groupingBy { DestinationNamePolicy.key(requireNotNull(it.proposed)) }.eachCount()
        return java.util.Collections.unmodifiableList(rows.map { row ->
            if (row.status != BatchRenameStatus.AVAILABLE_IN_SNAPSHOT) row
            else if ((counts[DestinationNamePolicy.key(requireNotNull(row.proposed))] ?: 0) > 1)
                row.copy(status=BatchRenameStatus.BATCH_CONFLICT)
            else if (!listing.complete) row.copy(status=BatchRenameStatus.INCOMPLETE)
            else row
        })
    }
}
