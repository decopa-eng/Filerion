package com.decopa.filerion.core

import java.math.BigInteger
import java.util.Locale

/** Selected visible metadata only: no recursive size or transfer authority. */
internal data class SelectionSummary(val count: Int, val folders: Int, val files: Int,
                                     val unknownKind: Int, val unknownFileSizes: Int,
                                     val knownFileBytes: BigInteger)

/** One admitted selection for a synchronous UI refresh; never an operation plan. */
internal data class SelectionInspection(val chosen: List<DirectoryEntry>,val summary: SelectionSummary,
                                        val extensionMatch: Boolean,val mimeMatch: Boolean)

internal enum class SelectionMatch { EXTENSION, MIME }

/** Main-thread selection of observed objects, not permission or a file-operation plan. */
internal class ExplorerSelection {
    private var snapshot: DirectoryResult.Entries? = null
    private val observed = HashMap<String, DirectoryEntry>()
    private val selected = HashSet<String>()
    private var rangeAnchor: String? = null
    private var rangeOrder: List<String>? = null
    val hasRangeAnchor: Boolean get() = rangeAnchor != null
    val count: Int get() = selected.size

    fun active(listing: DirectoryResult.Entries): Boolean = snapshot === listing

    fun begin(listing: DirectoryResult.Entries): Boolean {
        end()
        if (listing.entries.size > DirectoryListing.MAX_ENTRIES) return false
        for (entry in listing.entries) {
            if (observed.put(entry.documentId, entry) != null) {
                end()
                return false
            }
        }
        snapshot = listing
        return true
    }

    fun end() {
        snapshot = null
        observed.clear()
        selected.clear()
        clearRange()
    }

    private fun clearRange() {
        rangeAnchor = null
        rangeOrder = null
    }

    fun resetRange(listing: DirectoryResult.Entries) {
        if (active(listing)) clearRange()
    }

    fun clear(listing: DirectoryResult.Entries): Boolean {
        if (!active(listing)) return false
        selected.clear()
        clearRange()
        return true
    }

    fun contains(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        active(listing) && observed[entry.documentId] === entry && entry.documentId in selected

    fun toggle(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean {
        if (!active(listing) || observed[entry.documentId] !== entry) return false
        clearRange()
        if (!selected.remove(entry.documentId)) selected.add(entry.documentId)
        return true
    }

    private fun visibleIds(visible: List<DirectoryEntry>, listing: DirectoryResult.Entries): Set<String>? {
        if (!active(listing) || visible.size > observed.size) return null
        val ids = HashSet<String>()
        for (entry in visible) {
            if (observed[entry.documentId] !== entry || !ids.add(entry.documentId)) return null
        }
        return ids
    }

    /** First long press anchors and selects a visible item; second adds the inclusive
     * range in the same observed order. Never selects an unloaded or hidden item. */
    fun selectRange(entry: DirectoryEntry, visible: List<DirectoryEntry>,
                    listing: DirectoryResult.Entries): Boolean {
        val ids = visibleIds(visible, listing) ?: return false
        if (observed[entry.documentId] !== entry || entry.documentId !in ids) return false
        val order = visible.map { it.documentId }
        val anchor = rangeAnchor
        // A valid new visible scope invalidates the old anchor even when
        // its first item or another selected item is no longer visible.
        if (anchor != null && rangeOrder != order) {
            clearRange()
            return false
        }
        if (!ids.containsAll(selected)) return false
        if (anchor == null) {
            selected.add(entry.documentId)
            rangeAnchor = entry.documentId
            rangeOrder = order
            return true
        }
        val start = order.indexOf(anchor)
        val end = order.indexOf(entry.documentId)
        if (start < 0 || end < 0) {
            clearRange()
            return false
        }
        for (i in minOf(start,end)..maxOf(start,end)) selected.add(order[i])
        clearRange()
        return true
    }

    /** Reject hidden, stale or cloned selections; return exact observed objects. */
    fun selectedVisible(visible: List<DirectoryEntry>, listing: DirectoryResult.Entries): List<DirectoryEntry>? {
        val ids = visibleIds(visible, listing) ?: return null
        if (!ids.containsAll(selected)) return null
        return visible.filter { it.documentId in selected }
    }

    /** Summarize only the exact currently visible selected objects.
     * Unknown types and folder contents are excluded from the byte total.
     * BigInteger preserves exact sums even for hostile maximum-size metadata. */
    fun summarizeVisible(visible: List<DirectoryEntry>, listing: DirectoryResult.Entries): SelectionSummary? =
        selectedVisible(visible,listing)?.let(::summarize)

    /** Admit once for the summary and button states. Actions still validate
     * their current listing/selection independently before execution. */
    fun inspectVisible(visible: List<DirectoryEntry>,listing: DirectoryResult.Entries): SelectionInspection? {
        val chosen = selectedVisible(visible,listing) ?: return null
        val single = chosen.singleOrNull()
        return SelectionInspection(chosen,summarize(chosen),
            single?.let { matchKey(it,SelectionMatch.EXTENSION) != null } == true,
            single?.let { matchKey(it,SelectionMatch.MIME) != null } == true)
    }

    private fun summarize(chosen: List<DirectoryEntry>): SelectionSummary {
        var folders = 0
        var files = 0
        var unknownKind = 0
        var unknownSizes = 0
        var bytes = BigInteger.ZERO
        for (entry in chosen) {
            when {
                entry.isDirectory -> folders++
                StorageAnalysis.kindOf(entry) == null -> unknownKind++
                else -> {
                    files++
                    val size = entry.sizeBytes
                    if (size == null) unknownSizes++ else bytes = bytes.add(BigInteger.valueOf(size))
                }
            }
        }
        return SelectionSummary(chosen.size,folders,files,unknownKind,unknownSizes,bytes)
    }

    /** Only a single selected object that is still visible may enter the copy flow. */
    fun singleVisible(visible: List<DirectoryEntry>, listing: DirectoryResult.Entries): DirectoryEntry? {
        if (selected.size != 1) return null
        val ids = visibleIds(visible, listing) ?: return null
        val id = selected.single()
        return if (id in ids) observed[id] else null
    }

    /** Match declared metadata, not actual content type or operation authority.
     * Only known files and an unambiguous final ASCII suffix are eligible. */
    private fun matchKey(entry: DirectoryEntry, mode: SelectionMatch): String? {
        val mime = entry.mimeType ?: return null
        if (entry.isDirectory || !ExportPolicy.validMime(mime)) return null
        if (mode == SelectionMatch.MIME) return mime.lowercase(Locale.ROOT)
        val name = entry.displayName
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || name.length - dot - 1 !in 1..32) return null
        val suffix = name.substring(dot + 1)
        if (suffix.any { it !in 'A'..'Z' && it !in 'a'..'z' &&
                it !in '0'..'9' && it !in "_+-" }) return null
        return suffix.lowercase(Locale.ROOT)
    }

    fun canSelectMatching(mode: SelectionMatch, visible: List<DirectoryEntry>,
                          listing: DirectoryResult.Entries): Boolean =
        singleVisible(visible,listing)?.let { matchKey(it,mode) != null } == true

    /** Replace selection by matches of the sole visible selected file.
     * Unknown types, folders, hidden rows and stale snapshots cannot match. */
    fun selectMatching(mode: SelectionMatch, visible: List<DirectoryEntry>,
                       listing: DirectoryResult.Entries): Boolean {
        val source = singleVisible(visible,listing) ?: return false
        val key = matchKey(source,mode) ?: return false
        val matches = visible.filter { matchKey(it,mode) == key }
        selected.clear()
        matches.forEach { selected.add(it.documentId) }
        clearRange()
        return true
    }

    /** Replace selection with exactly the currently visible, observed objects. */
    fun selectVisible(visible: List<DirectoryEntry>, listing: DirectoryResult.Entries): Boolean {
        val ids = visibleIds(visible, listing) ?: return false
        selected.clear()
        selected.addAll(ids)
        clearRange()
        return true
    }

    /** Invert only a visible subset of a complete observed directory.
     * An incomplete provider listing cannot define the inverse scope.
     * Reject atomically, retaining the selection and range anchor. */
    fun invertVisible(visible: List<DirectoryEntry>, listing: DirectoryResult.Entries): Boolean {
        if (!listing.complete) return false
        val ids = visibleIds(visible, listing) ?: return false
        val inverse = ids - selected
        selected.clear()
        selected.addAll(inverse)
        clearRange()
        return true
    }
}
