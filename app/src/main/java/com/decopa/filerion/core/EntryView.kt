package com.decopa.filerion.core

import java.text.Collator
import java.util.Locale

enum class EntryOrder { NAME_ASC, NAME_DESC, SIZE_DESC, MODIFIED_DESC }

/** In-memory presentation of the already bounded listing; no additional provider IO. */
object EntryView {
    fun select(entries: List<DirectoryEntry>, query: String, order: EntryOrder,
               locale: Locale = Locale.getDefault()): List<DirectoryEntry> {
        require(entries.size <= DirectoryListing.MAX_ENTRIES)
        val needle = query.take(256).trim().lowercase(locale)
        val collator = Collator.getInstance(locale)
        fun name(a: DirectoryEntry, b: DirectoryEntry): Int {
            val cmp = collator.compare(a.displayName, b.displayName)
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
        return entries.filter { needle.isEmpty() || DisplayLabel.safe(it.displayName).lowercase(locale).contains(needle) }
            .sortedWith(comparator)
    }
}
