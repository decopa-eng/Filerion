package com.decopa.filerion.core

/** Versioned, bounded view preferences only. No root identifiers, names,
 * query text, authority, history, credentials or automatic restoration. */
internal class WorkspaceViewPreset private constructor(views: List<View>) {
    data class View(val order: EntryOrder, val type: EntryFilter)
    val views: List<View> = java.util.Collections.unmodifiableList(ArrayList(views))

    fun encode(): String = "1|" + views.joinToString("|") { it.order.name + ":" + it.type.name }

    companion object {
        const val MAX_CHARS = 512
        const val FILE_NAME = "workspace.filerion-views.txt"
        const val MIME = "text/plain"

        fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
            entry.mimeType == MIME && entry.displayName.endsWith(".filerion-views.txt",ignoreCase=true) &&
                !entry.isDirectory && DirectoryListing.containsUniqueRow(entry,listing) &&
                (entry.sizeBytes == null || entry.sizeBytes in 3L..MAX_CHARS.toLong())

        /** Read exact bounded ASCII; no truncation, fallback charset, or unknown fields. */
        fun read(open: () -> java.io.InputStream, expectedBytes: Long?,
                 cancelled: () -> Boolean = { false }): WorkspaceViewPreset {
            fun check() {
                if (cancelled() || Thread.currentThread().isInterrupted)
                    throw java.io.InterruptedIOException("View preset cancelled")
            }
            if (expectedBytes != null && expectedBytes !in 3L..MAX_CHARS.toLong())
                throw java.io.IOException("View preset size bound")
            check()
            val bytes = ByteArray((expectedBytes?.toInt() ?: MAX_CHARS)+1)
            try {
                var count = 0
                open().use { input ->
                    while (count < bytes.size) {
                        check()
                        val remaining = bytes.size-count
                        val n = input.read(bytes,count,remaining)
                        check()
                        if (n == -1) break
                        if (n <= 0 || n > remaining) throw java.io.IOException("Invalid stream progress")
                        count += n
                    }
                }
                check()
                if (count > MAX_CHARS || (expectedBytes != null && count.toLong() != expectedBytes) ||
                    (0 until count).any { bytes[it].toInt() !in 32..126 })
                    throw java.io.IOException("Invalid view preset payload")
                return decode(String(bytes,0,count,Charsets.US_ASCII))
                    ?: throw java.io.IOException("Invalid view preset schema")
            } finally { bytes.fill(0) }
        }

        fun <T : Any> capture(tabs: List<ExplorerTab<T>>): WorkspaceViewPreset? =
            if (tabs.size in 1..ExplorerTabs.MAX_TABS)
                WorkspaceViewPreset(tabs.map { View(it.order,it.type) }) else null

        fun decode(value: String): WorkspaceViewPreset? {
            if (value.length !in 3..MAX_CHARS) return null
            val fields = value.split('|')
            if (fields.firstOrNull() != "1" || fields.size !in 2..ExplorerTabs.MAX_TABS+1)
                return null
            val views = ArrayList<View>(fields.size-1)
            for (field in fields.drop(1)) {
                val parts = field.split(':')
                if (parts.size != 2) return null
                val order = EntryOrder.entries.firstOrNull { it.name == parts[0] } ?: return null
                val type = EntryFilter.entries.firstOrNull { it.name == parts[1] } ?: return null
                views.add(View(order,type))
            }
            return WorkspaceViewPreset(views)
        }
    }
}
