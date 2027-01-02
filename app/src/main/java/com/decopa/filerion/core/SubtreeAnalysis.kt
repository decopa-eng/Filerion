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

/** Exact, complete bounded source plan; no destination reservation or authority.
 * A file may be separately reobserved and copied through the ordinary
 * user-selected fresh-document path. Empty directories remain visible. */
internal class FolderCopyPlan private constructor(
    val root: TreeListingIdentity, val selected: DirectoryEntry,
    val start: FolderTrail, val folders: List<FolderTrail>, val files: List<File>,
    val bytes: Long
) {
    data class File(val parent: FolderTrail, val entry: DirectoryEntry,
                    val listing: DirectoryResult.Entries) {
        fun reobserve(current: DirectoryResult.Entries): DirectoryEntry? {
            if (!current.complete || current.treeIdentity != listing.treeIdentity ||
                current.entries.size > DirectoryListing.MAX_ENTRIES ||
                current.entries.map { it.documentId }.toSet().size != current.entries.size ||
                current.entries.map { DestinationNamePolicy.key(it.displayName) }.toSet().size != current.entries.size)
                return null
            return current.entries.singleOrNull { it.documentId == entry.documentId }
                ?.takeIf { it == entry && ExportPolicy.eligible(it,current) }
        }
    }

    companion object {
        fun build(parent: FolderTrail, listing: DirectoryResult.Entries, selected: DirectoryEntry,
                  cancelled: () -> Boolean, timedOut: () -> Boolean,
                  list: (FolderTrail) -> DirectoryResult): FolderCopyPlan {
            val root = listing.treeIdentity ?: throw IOException("Unbound source folder")
            if (!listing.complete || root.folderId != (parent.currentId ?: root.rootId) ||
                root.parentId != (parent.parentId ?: root.rootId) ||
                listing.entries.size > DirectoryListing.MAX_ENTRIES ||
                listing.entries.map { it.documentId }.toSet().size != listing.entries.size ||
                selected.virtualDocument == true || DestinationNamePolicy.rejection(selected.displayName) != null ||
                selected.documentId == root.rootId) throw IOException("Invalid selected folder")
            val start = parent.enter(selected,listing) ?: throw IOException("Unobserved folder")
            val folders = ArrayList<FolderTrail>()
            val files = ArrayList<File>()
            var bytes = 0L
            var current: DirectoryResult.Entries? = null
            val walked = SubtreeAnalysis.walk(start,cancelled,timedOut,{ folder ->
                val observed = list(folder)
                if (observed is DirectoryResult.Entries) {
                    if (!observed.complete || observed.treeIdentity != TreeListingIdentity(
                            root.authority,root.rootId,requireNotNull(folder.currentId),
                            folder.parentId ?: root.rootId) ||
                        observed.entries.size > DirectoryListing.MAX_ENTRIES)
                        throw IOException("Incomplete or unbound subtree")
                    val names = HashSet<String>()
                    for (entry in observed.entries) {
                        if (cancelled() || Thread.currentThread().isInterrupted)
                            throw InterruptedIOException("Copy plan cancelled")
                        if (entry.documentId == root.rootId || entry.virtualDocument == true ||
                            DestinationNamePolicy.rejection(entry.displayName) != null ||
                            !names.add(DestinationNamePolicy.key(entry.displayName)))
                            throw IOException("Ambiguous or unsupported subtree entry")
                    }
                    folders.add(folder)
                    current = observed
                }
                observed
            }) { folder,entry ->
                val snapshot = requireNotNull(current)
                if (!entry.isDirectory) {
                    val size = entry.sizeBytes
                    if (size == null || !ExportPolicy.eligible(entry,snapshot) ||
                        files.size >= BatchStagePlan.MAX_ITEMS ||
                        size > BatchCopyPolicy.MAX_TOTAL_BYTES - bytes)
                        throw IOException("Unsupported file or copy budget exceeded")
                    bytes += size
                    files.add(File(folder,entry,snapshot))
                }
                true
            }
            if (!walked.complete) throw IOException("Subtree plan incomplete")
            return FolderCopyPlan(root,selected,start,
                java.util.Collections.unmodifiableList(folders),
                java.util.Collections.unmodifiableList(files),bytes)
        }
    }
}
