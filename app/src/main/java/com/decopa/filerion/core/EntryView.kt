package com.decopa.filerion.core

import java.util.Locale

enum class EntryOrder { NAME_ASC, NAME_DESC, SIZE_DESC, MODIFIED_DESC, SIZE_ASC, MODIFIED_ASC }

/** Provider-declared MIME categories, never inferred from file names. */
enum class EntryFilter { ALL, FOLDERS, FILES, IMAGE, VIDEO, AUDIO, ARCHIVE, DOCUMENT, APPLICATION, OTHER, UNKNOWN;
    companion object {
        /** Same category used in the storage report and loaded-folder view. */
        internal fun fromStorageKind(kind: StorageKind): EntryFilter = when (kind) {
            StorageKind.IMAGE -> IMAGE
            StorageKind.VIDEO -> VIDEO
            StorageKind.AUDIO -> AUDIO
            StorageKind.ARCHIVE -> ARCHIVE
            StorageKind.DOCUMENT -> DOCUMENT
            StorageKind.APPLICATION -> APPLICATION
            StorageKind.OTHER -> OTHER
        }
    }

    internal fun matches(entry: DirectoryEntry): Boolean {
        if (this == ALL) return true
        if (entry.isDirectory) return this == FOLDERS
        if (this == FOLDERS) return false
        val kind = StorageAnalysis.kindOf(entry)
        return when (this) {
            ALL, FOLDERS -> false
            FILES -> kind != null
            UNKNOWN -> kind == null
            IMAGE -> kind == StorageKind.IMAGE
            VIDEO -> kind == StorageKind.VIDEO
            AUDIO -> kind == StorageKind.AUDIO
            ARCHIVE -> kind == StorageKind.ARCHIVE
            DOCUMENT -> kind == StorageKind.DOCUMENT
            APPLICATION -> kind == StorageKind.APPLICATION
            OTHER -> kind == StorageKind.OTHER
        }
    }
}

/** In-memory presentation of the already bounded listing; no additional provider IO. */
object EntryView {
    const val MAX_QUERY_CHARS = 256

    /** One extra visible unit retains the invalid state; never search a truncated prefix. */
    internal fun boundedQuery(query: String): String = query.take(MAX_QUERY_CHARS + 1)

    internal fun overflowReplacement(remaining: Int, inserted: Int): String? {
        require(remaining in 0..MAX_QUERY_CHARS+1 && inserted >= 0)
        if (inserted <= MAX_QUERY_CHARS-remaining) return null
        return "…".repeat(MAX_QUERY_CHARS+1-remaining)
    }

    fun select(entries: List<DirectoryEntry>, query: String, order: EntryOrder,
               locale: Locale = Locale.getDefault(), type: EntryFilter = EntryFilter.ALL): List<DirectoryEntry> {
        require(entries.size <= DirectoryListing.MAX_ENTRIES)
        return ordered(filtered(entries,query,locale,type),order,locale)
    }

    /** Main-thread, render-scoped snapshot. Retains only bounded entry
     * references and one sorted order, not a query history or name keys.
     * Replaced along with the listing/render; never a provider locator. */
    internal class Prepared(entries: List<DirectoryEntry>, private val locale: Locale = Locale.getDefault()) {
        private val rows: List<DirectoryEntry>
        private var lastOrder: EntryOrder? = null
        private var sorted: List<DirectoryEntry> = emptyList()

        init {
            require(entries.size <= DirectoryListing.MAX_ENTRIES)
            rows = entries.toList()
        }

        fun select(query: String, order: EntryOrder, type: EntryFilter = EntryFilter.ALL): List<DirectoryEntry> {
            if (lastOrder != order) {
                sorted = ordered(rows,order,locale)
                lastOrder = order
            }
            // Return a separate list even for an empty query: callers cannot
            // mutate the retained sorted list through the returned reference.
            return filtered(sorted,query,locale,type)
        }
    }

    private fun filtered(entries: List<DirectoryEntry>, query: String, locale: Locale,
                         type: EntryFilter): List<DirectoryEntry> {
        if (query.length > MAX_QUERY_CHARS) return emptyList()
        val needle = query.trim().lowercase(locale)
        return entries.filter {
            type.matches(it) && (needle.isEmpty() || DisplayLabel.safe(it.displayName).lowercase(locale).contains(needle))
        }
    }

    private fun ordered(visible: List<DirectoryEntry>, order: EntryOrder,
                        locale: Locale): List<DirectoryEntry> {
        val natural = NaturalNameOrder(locale)
        val keys = java.util.IdentityHashMap<DirectoryEntry, String>(visible.size)
        for (entry in visible) keys[entry] = natural.key(DisplayLabel.safe(entry.displayName))
        fun name(a: DirectoryEntry, b: DirectoryEntry): Int {
            val cmp = natural.compare(requireNotNull(keys[a]), requireNotNull(keys[b]))
            return if (cmp != 0) cmp else a.documentId.compareTo(b.documentId)
        }
        fun compareKnown(a: Long?, b: Long?, descending: Boolean): Int = when {
            a == null && b == null -> 0
            a == null -> 1
            b == null -> -1
            else -> if (descending) b.compareTo(a) else a.compareTo(b)
        }
        // Precompute metadata once for the relevant sort. Invalid file MIME
        // or directory sizes never become known file lengths. A zero date is
        // the same unavailable sentinel used by EntryProperties.
        val sizeKeys = if (order == EntryOrder.SIZE_ASC || order == EntryOrder.SIZE_DESC)
            java.util.IdentityHashMap<DirectoryEntry, Long?>(visible.size).apply {
                for (entry in visible)
                    put(entry,if (StorageAnalysis.kindOf(entry) != null) entry.sizeBytes else null)
            }
        else null
        fun fileSize(entry: DirectoryEntry): Long? = requireNotNull(sizeKeys)[entry]
        fun knownModified(entry: DirectoryEntry): Long? = entry.modifiedMillis?.takeIf { it > 0 }
        val comparator = Comparator<DirectoryEntry> { a, b ->
            if (a.isDirectory != b.isDirectory) {
                if (a.isDirectory) -1 else 1
            } else {
                val primary = when (order) {
                    EntryOrder.NAME_ASC -> name(a, b)
                    EntryOrder.NAME_DESC -> name(b, a)
                    EntryOrder.SIZE_DESC -> compareKnown(fileSize(a), fileSize(b), true)
                    EntryOrder.MODIFIED_DESC -> compareKnown(knownModified(a), knownModified(b), true)
                    EntryOrder.SIZE_ASC -> compareKnown(fileSize(a), fileSize(b), false)
                    EntryOrder.MODIFIED_ASC -> compareKnown(knownModified(a), knownModified(b), false)
                }
                if (primary != 0) primary else name(a, b)
            }
        }
        return visible.sortedWith(comparator)
    }
}
