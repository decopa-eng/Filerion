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
        val rows = ArrayList<DirectoryEntry>(DirectoryListing.MAX_ENTRIES)
        val walked = walk(start,cancelled,timedOut,list) { _,entry -> rows.add(entry); true }
        val storage = StorageAnalysis.analyze(DirectoryResult.Entries(rows,walked.complete))
            ?: throw IOException("Invalid scan metadata")
        if (cancelled() || Thread.currentThread().isInterrupted) throw InterruptedIOException("Scan cancelled")
        return Report(storage,walked.queriedFolders)
    }

    internal data class Walk(val queriedFolders: Int, val observedRows: Int, val complete: Boolean)

    /** One shared bounded traversal for storage analysis and filename search.
     * A visitor returning false stops with an explicitly partial observation. */
    internal fun walk(start: FolderTrail, cancelled: () -> Boolean, timedOut: () -> Boolean,
                      list: (FolderTrail) -> DirectoryResult,
                      visit: (FolderTrail,DirectoryEntry) -> Boolean): Walk {
        val pending = ArrayDeque<FolderTrail>()
        pending.add(start)
        val seen = HashSet(start.ancestorIds)
        var observedRows = 0
        var queried = 0
        var complete = true
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw InterruptedIOException("Scan cancelled")
        }
        traversal@ while (pending.isNotEmpty()) {
            check()
            if (queried >= MAX_FOLDERS || timedOut() || observedRows >= DirectoryListing.MAX_ENTRIES) {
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
            // A clipped report must not hide an identity conflict already returned
            // by the provider. Validate the bounded page before retaining its prefix.
            for (entry in listing.entries) {
                check()
                if (!seen.add(entry.documentId)) throw IOException("Ambiguous or cyclic identity")
            }
            val remaining = DirectoryListing.MAX_ENTRIES - observedRows
            val clipped = listing.entries.size > remaining
            for (entry in listing.entries.take(remaining)) {
                check()
                observedRows++
                if (!visit(folder,entry)) {
                    complete = false
                    break@traversal
                }
                if (entry.isDirectory) {
                    if (folder.depth-start.depth >= MAX_DEPTH || folder.depth >= FolderTrail.MAX_DEPTH) {
                        complete = false
                    } else {
                        val child = folder.enter(entry,listing) ?: throw IOException("Invalid child")
                        pending.add(child)
                    }
                }
            }
            if (clipped || !listing.complete || timedOut()) {
                complete = false
                break
            }
        }
        check()
        return Walk(queried,observedRows,complete)
    }
}
