package com.decopa.filerion.core

import java.io.IOException
import java.io.InterruptedIOException
import java.util.ArrayDeque

/** Bounded advisory metadata walk. Callback revalidates each observed folder's grant
 * and containment. Time budget is cooperative, not a provider response timeout. */
internal object SubtreeAnalysis {
    const val MAX_FOLDERS = 32
    const val MAX_DEPTH = 8
    const val MAX_MILLIS = 5000L
    data class Report(val storage: StorageReport, val queriedFolders: Int)

    fun scan(start: FolderTrail, cancelled: () -> Boolean, timedOut: () -> Boolean,
             list: (FolderTrail) -> DirectoryResult): Report {
        val pending = ArrayDeque<FolderTrail>()
        pending.add(start)
        val seen = HashSet(start.ancestorIds)
        val rows = ArrayList<DirectoryEntry>(DirectoryListing.MAX_ENTRIES)
        var queried = 0
        var complete = true
        fun check() { if (cancelled()) throw InterruptedIOException("Scan cancelled") }
        while (pending.isNotEmpty()) {
            check()
            if (queried >= MAX_FOLDERS || timedOut() || rows.size >= DirectoryListing.MAX_ENTRIES) {
                complete = false
                break
            }
            val folder = pending.removeFirst()
            val listing = when (val result = list(folder)) {
                is DirectoryResult.Entries -> result
                is DirectoryResult.Failure -> when (result.reason) {
                    ListingFailure.DENIED -> throw SecurityException("Scan scope denied")
                    ListingFailure.CANCELLED -> throw InterruptedIOException("Scan cancelled")
                    else -> throw IOException("Directory unavailable")
                }
            }
            check()
            queried++
            if (listing.entries.size > DirectoryListing.MAX_ENTRIES)
                throw IOException("Invalid listing")
            for (entry in listing.entries) {
                if (rows.size == DirectoryListing.MAX_ENTRIES) {
                    complete = false
                    break
                }
                if (!seen.add(entry.documentId)) throw IOException("Ambiguous or cyclic identity")
                rows.add(entry)
                if (entry.isDirectory) {
                    if (folder.depth-start.depth >= MAX_DEPTH || folder.depth >= FolderTrail.MAX_DEPTH) {
                        complete = false
                    } else {
                        val child = folder.enter(entry,listing) ?: throw IOException("Invalid child")
                        pending.add(child)
                    }
                }
            }
            if (!listing.complete || timedOut()) {
                complete = false
                break
            }
        }
        check()
        val storage = StorageAnalysis.analyze(DirectoryResult.Entries(rows,complete))
            ?: throw IOException("Invalid scan metadata")
        check()
        return Report(storage,queried)
    }
}
