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

    /** No stale names returned; a foreign, incomplete or ambiguous listing cannot
     * resolve history. Returned objects are from the present listing, not history. */
    fun visible(tabId: Long, trail: FolderTrail, listing: DirectoryResult.Entries): List<DirectoryEntry> {
        if (!enabled || !listing.complete || listing.entries.size > DirectoryListing.MAX_ENTRIES) return emptyList()
        val rows = HashMap<String,DirectoryEntry>()
        for (entry in listing.entries) if (rows.put(entry.documentId,entry) != null) return emptyList()
        val current = observations.filter { it.tabId == tabId && it.trail === trail }
        val result = ArrayList<DirectoryEntry>(current.size)
        for (item in current) {
            val row = rows[item.entry.documentId]
            if (row == null || row.isDirectory || !item.entry.matchesKnownMetadata(row)) observations.remove(item)
            else result.add(row)
        }
        return result
    }

    companion object { const val MAX_ROWS = 16 }
}
