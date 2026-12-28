package com.decopa.filerion.core

import java.math.BigInteger

/** Selected visible metadata only: no recursive size or transfer authority. */
internal data class SelectionSummary(val count: Int, val folders: Int, val files: Int,
                                     val unknownKind: Int, val unknownFileSizes: Int,
                                     val knownFileBytes: BigInteger)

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
        if (observed[entry.documentId] !== entry || entry.documentId !in ids ||
            !ids.containsAll(selected)) return false
        val order = visible.map { it.documentId }
        val anchor = rangeAnchor
        if (anchor == null) {
            selected.add(entry.documentId)
            rangeAnchor = entry.documentId
            rangeOrder = order
            return true
        }
        if (rangeOrder != order) {
            clearRange()
            return false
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
    fun summarizeVisible(visible: List<DirectoryEntry>, listing: DirectoryResult.Entries): SelectionSummary? {
        val chosen = selectedVisible(visible,listing) ?: return null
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

    /** Replace selection with exactly the currently visible, observed objects. */
    fun selectVisible(visible: List<DirectoryEntry>, listing: DirectoryResult.Entries): Boolean {
        val ids = visibleIds(visible, listing) ?: return false
        selected.clear()
        selected.addAll(ids)
        clearRange()
        return true
    }

    /** Invert only the visible subset; no hidden selection survives. */
    fun invertVisible(visible: List<DirectoryEntry>, listing: DirectoryResult.Entries): Boolean {
        val ids = visibleIds(visible, listing) ?: return false
        val inverse = ids - selected
        selected.clear()
        selected.addAll(inverse)
        clearRange()
        return true
    }
}
