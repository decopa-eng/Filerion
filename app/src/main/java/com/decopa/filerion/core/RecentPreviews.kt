package com.decopa.filerion.core

/** Explicitly opted-in, foreground-only history of successful read-only previews.
 * No URI, bytes, search text, persistent state or automatic access authority.
 * Resolve only against the exact live folder context and fresh complete listing.
 * Main-thread owned; callers enforce current OS grant and request epoch. */
internal class RecentPreviews {
    private data class Observation(val tabId: Long, val trail: FolderTrail, val entry: DirectoryEntry)
    private val observations = ArrayList<Observation>(MAX_ROWS)
    var enabled = false
        private set

    fun setRecording(value: Boolean) {
        enabled = value
        if (!value) observations.clear()
    }

    fun clear() { observations.clear() }
    fun endSession() { setRecording(false) }
    fun clearTab(tabId: Long) { observations.removeAll { it.tabId == tabId } }

    fun record(tabId: Long, trail: FolderTrail, entry: DirectoryEntry,
               listing: DirectoryResult.Entries) {
        if (!enabled || !listing.complete || listing.entries.size > DirectoryListing.MAX_ENTRIES ||
            entry.isDirectory || listing.entries.singleOrNull { it.documentId == entry.documentId } !== entry ||
            listing.entries.map { it.documentId }.toSet().size != listing.entries.size) return
        observations.removeAll {
            it.tabId == tabId && it.trail === trail && it.entry.documentId == entry.documentId
        }
        observations.add(0,Observation(tabId,trail,entry))
        if (observations.size > MAX_ROWS) observations.removeAt(observations.lastIndex)
    }

    /** Reconcile at every admitted listing delivery, not just when history opens.
     * Observed loss of an entry, incomplete/ambiguous data, or changed known
     * metadata must not allow an old reference to reappear on a later listing.
     * No extra provider observation or access authority is introduced. */
    fun observeListing(tabId: Long, trail: FolderTrail, listing: DirectoryResult) {
        if (!enabled || observations.none { it.tabId == tabId && it.trail === trail }) return
        if (listing is DirectoryResult.Entries) visible(tabId,trail,listing)
        else clearContext(tabId,trail)
    }

    private fun clearContext(tabId: Long, trail: FolderTrail) {
        observations.removeAll { it.tabId == tabId && it.trail === trail }
    }

    /** Return only present listing objects. Newly known optional metadata is
     * bound to the observation so a later loss/change cannot revive it.
     * On explicit history display/action, callers supply the current local
     * document grant check. An observed denial removes that history reference,
     * so a later permission grant cannot silently revive it. Listing-only
     * reconciliation does not introduce per-document permission calls. */
    fun visible(tabId: Long, trail: FolderTrail, listing: DirectoryResult.Entries,
                granted: (DirectoryEntry) -> Boolean = { true }): List<DirectoryEntry> {
        if (!enabled) return emptyList()
        if (observations.none { it.tabId == tabId && it.trail === trail }) return emptyList()
        if (!listing.complete || listing.entries.size > DirectoryListing.MAX_ENTRIES) {
            clearContext(tabId,trail)
            return emptyList()
        }
        val rows = HashMap<String,DirectoryEntry>()
        for (entry in listing.entries) {
            if (rows.put(entry.documentId,entry) != null) {
                clearContext(tabId,trail)
                return emptyList()
            }
        }
        val result = ArrayList<DirectoryEntry>()
        val iterator = observations.listIterator()
        while (iterator.hasNext()) {
            val item = iterator.next()
            if (item.tabId != tabId || item.trail !== trail) continue
            val row = rows[item.entry.documentId]
            if (row == null || row.isDirectory || !item.entry.matchesKnownMetadata(row) ||
                !granted(row)) iterator.remove()
            else {
                iterator.set(item.copy(entry=row))
                result.add(row)
            }
        }
        return result
    }

    companion object { const val MAX_ROWS = 16 }
}
