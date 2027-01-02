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
    enum class Mode { LITERAL, NUMBER, EXTENSION }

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
             find: String, replacement: String, mode: Mode = Mode.LITERAL): List<BatchRenameRow>? {
        if (find.length > MAX_TERM || replacement.length > MAX_TERM ||
            listing.entries.size > DirectoryListing.MAX_ENTRIES || selected.isEmpty() ||
            selected.size > listing.entries.size) return null
        when (mode) {
            Mode.LITERAL -> if (find.isEmpty()) return null
            Mode.NUMBER -> if (replacement.isNotEmpty()) return null
            Mode.EXTENSION -> if (find.isNotEmpty() || replacement.any {
                it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' && it != '_' && it != '-'
            }) return null
        }
        val byId = listing.entries.associateBy { it.documentId }
        if (byId.size != listing.entries.size ||
            selected.map { it.documentId }.toSet().size != selected.size ||
            selected.any { byId[it.documentId] !== it }) return null
        val occupied = listing.entries.groupingBy { DestinationNamePolicy.key(it.displayName) }.eachCount()
        // Stable mapping regardless of screen sort or device locale; IDs are not displayed.
        val rows = selected.sortedBy { it.documentId }.mapIndexed { index,entry ->
            val mime = entry.mimeType
            if (entry.isDirectory || mime == null || !ExportPolicy.validMime(mime))
                BatchRenameRow(entry,null,BatchRenameStatus.UNSUPPORTED_SOURCE)
            else {
                val original = entry.displayName
                val name = when (mode) {
                    Mode.LITERAL -> if (original.contains(find)) propose(original,find,replacement) else original
                    Mode.NUMBER -> {
                        // Ordinal refers to the entire captured selection, including
                        // unsupported rows. Never renumber after a conflict.
                        val prefix = find+(index+1).toString().padStart(3,'0')+"_"
                        if (prefix.length+original.length > DestinationNamePolicy.MAX_UTF8_BYTES) null
                        else prefix+original
                    }
                    Mode.EXTENSION -> {
                        // A sole leading dot is part of the base name. Replace only
                        // the last suffix; empty extension explicitly removes it.
                        val at = original.lastIndexOf('.').takeIf { it > 0 } ?: original.length
                        val suffix = if (replacement.isEmpty()) "" else "."+replacement
                        if (at+suffix.length > DestinationNamePolicy.MAX_UTF8_BYTES) null
                        else original.substring(0,at)+suffix
                    }
                }
                val status = when {
                    name == entry.displayName -> BatchRenameStatus.UNCHANGED
                    name == null || DestinationNamePolicy.rejection(name) != null -> BatchRenameStatus.INVALID_NAME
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

/** Read-only dependency analysis and exact snapshot recheck. Neither an
 * available name nor a matching observation establishes a provider mutation
 * contract, stable content version, or permission to rename an object. */
internal class BatchRenameReview private constructor(
    val scope: TreeListingIdentity,
    private val original: Map<String,DirectoryEntry>,
    val rows: List<BatchRenameRow>,
    private val dependencies: Map<String,Dependency>
) {
    enum class Dependency { OCCUPIED_BY_SELECTED, CYCLE, AMBIGUOUS_NAME }
    fun dependency(row: BatchRenameRow): Dependency? = dependencies[row.source.documentId]

    fun matches(current: DirectoryResult.Entries): Boolean =
        current.complete && current.treeIdentity == scope &&
            current.entries.size == original.size &&
            current.entries.associateBy { it.documentId } == original

    companion object {
        fun capture(listing: DirectoryResult.Entries, rows: List<BatchRenameRow>): BatchRenameReview? {
            val scope = listing.treeIdentity ?: return null
            if (!listing.complete || listing.entries.size > DirectoryListing.MAX_ENTRIES ||
                rows.isEmpty() || rows.size > listing.entries.size) return null
            val original = listing.entries.associateBy { it.documentId }
            if (original.size != listing.entries.size ||
                rows.map { it.source.documentId }.toSet().size != rows.size ||
                rows.any { original[it.source.documentId] !== it.source }) return null
            val selected = rows.associateBy { it.source.documentId }
            val byName = listing.entries.groupBy { DestinationNamePolicy.key(it.displayName) }
            val edges = HashMap<String,String>()
            val dependencies = HashMap<String,Dependency>()
            for (row in rows) {
                val name = row.proposed ?: continue
                if (name == row.source.displayName || DestinationNamePolicy.rejection(name) != null ||
                    row.status == BatchRenameStatus.UNSUPPORTED_SOURCE ||
                    row.status == BatchRenameStatus.SAME_KEY) continue
                val occupied = byName[DestinationNamePolicy.key(name)] ?: continue
                val id = row.source.documentId
                if (occupied.size != 1) {
                    dependencies[id] = Dependency.AMBIGUOUS_NAME
                    continue
                }
                val other = occupied.single().documentId
                if (other != id && other in selected) {
                    dependencies[id] = Dependency.OCCUPIED_BY_SELECTED
                    edges[id] = other
                }
            }
            // Functional graph: walk each component once, mark only actual
            // cycle members. A chain leading into a cycle stays blocked too.
            val done = HashSet<String>()
            for (id in edges.keys) {
                if (id in done) continue
                val path = LinkedHashSet<String>()
                var at: String? = id
                while (at != null && at !in done && path.add(at)) at = edges[at]
                val cycle = at
                if (cycle != null && cycle in path) {
                    for (member in path.dropWhile { it != cycle })
                        dependencies[member] = Dependency.CYCLE
                }
                done.addAll(path)
            }
            return BatchRenameReview(scope,original.toMap(),
                java.util.Collections.unmodifiableList(ArrayList(rows)),dependencies.toMap())
        }
    }
}
