package com.decopa.filerion.core

import java.util.Locale

enum class EntryOrder { NAME_ASC, NAME_DESC, SIZE_DESC, MODIFIED_DESC }

/** Provider-declared MIME categories, never inferred from file names. */
enum class EntryFilter { ALL, FOLDERS, FILES, IMAGE, VIDEO, AUDIO, ARCHIVE, DOCUMENT, APPLICATION, OTHER, UNKNOWN;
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
    fun select(entries: List<DirectoryEntry>, query: String, order: EntryOrder,
               locale: Locale = Locale.getDefault(), type: EntryFilter = EntryFilter.ALL): List<DirectoryEntry> {
        require(entries.size <= DirectoryListing.MAX_ENTRIES)
        val needle = query.take(256).trim().lowercase(locale)
        val visible = entries.filter {
            type.matches(it) && (needle.isEmpty() || DisplayLabel.safe(it.displayName).lowercase(locale).contains(needle))
        }
        val natural = NaturalNameOrder(locale)
        val keys = java.util.IdentityHashMap<DirectoryEntry, String>(visible.size)
        for (entry in visible) keys[entry] = natural.key(DisplayLabel.safe(entry.displayName))
        fun name(a: DirectoryEntry, b: DirectoryEntry): Int {
            val cmp = natural.compare(requireNotNull(keys[a]), requireNotNull(keys[b]))
            return if (cmp != 0) cmp else a.documentId.compareTo(b.documentId)
        }
        fun descendingKnown(a: Long?, b: Long?): Int = when {
            a == null && b == null -> 0
            a == null -> 1
            b == null -> -1
            else -> b.compareTo(a)
        }
        val comparator = Comparator<DirectoryEntry> { a, b ->
            if (a.isDirectory != b.isDirectory) {
                if (a.isDirectory) -1 else 1
            } else {
                val primary = when (order) {
                    EntryOrder.NAME_ASC -> name(a, b)
                    EntryOrder.NAME_DESC -> name(b, a)
                    EntryOrder.SIZE_DESC -> descendingKnown(a.sizeBytes, b.sizeBytes)
                    EntryOrder.MODIFIED_DESC -> descendingKnown(a.modifiedMillis, b.modifiedMillis)
                }
                if (primary != 0) primary else name(a, b)
            }
        }
        return visible.sortedWith(comparator)
    }
}
