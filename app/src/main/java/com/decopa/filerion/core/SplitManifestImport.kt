package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream

/** Interpret only a user-selected manifest, never resolve part names or grant
 * authority. The manifest is an integrity claim, not authenticated provenance. */
internal object SplitManifestImport {
    private const val MAX = SplitMerge.MAX_MANIFEST_CHARS

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        FileChecksum.eligible(entry,listing) &&
            entry.displayName.endsWith(".parts",ignoreCase=true) &&
            (entry.sizeBytes == null || entry.sizeBytes in 1L..MAX.toLong())

    /** Compare only an explicitly selected distinct row with one reviewed part claim.
     * Names never resolve objects. No whole-file or manifest authenticity claim. */
    fun partEligible(manifestEntry: DirectoryEntry, entry: DirectoryEntry,
                     listing: DirectoryResult.Entries, part: SplitMerge.Part): Boolean =
        listing.complete && eligible(manifestEntry,listing) &&
            entry.documentId != manifestEntry.documentId && FileChecksum.eligible(entry,listing) &&
            part.index in 0 until SplitMerge.MAX_PARTS && part.bytes in 0L..SplitMerge.MAX_BYTES &&
            (entry.sizeBytes == null || entry.sizeBytes == part.bytes)

    fun verifyPartObserved(manifestEntry: DirectoryEntry, entry: DirectoryEntry,
                           listing: DirectoryResult.Entries, observedSize: Long?,
                           manifest: SplitMerge.Manifest, index: Int, open: () -> InputStream,
                           cancelled: () -> Boolean = { false }): Boolean {
        // Validate even a caller-constructed manifest before opening a stream.
        SplitMerge.encode(manifest)
        val part = manifest.parts.getOrNull(index) ?: throw IOException("Invalid part index")
        if (!partEligible(manifestEntry,entry,listing,part) ||
            (entry.sizeBytes != null && entry.sizeBytes != observedSize) ||
            (observedSize != null && observedSize != part.bytes))
            throw IOException("Unsupported part observation")
        // The canonical part claim is bounded even if provider size is unknown.
        val buffer = ByteArray(minOf(64 * 1024L,part.bytes+1).toInt())
        try {
            val evidence = StagedCopy.hashExact(open,part.bytes,buffer,cancelled)
            return evidence.sha256 == part.sha256
        } finally { buffer.fill(0) }
    }

    /** Build a bounded exact-identity index once per admission. Null means an
     * ambiguous ID; a third occurrence must not revive it. Never resolve names. */
    private fun uniqueRows(manifestEntry: DirectoryEntry, listing: DirectoryResult.Entries):
            Map<String,DirectoryEntry?>? {
        if (!listing.complete || listing.entries.size > DirectoryListing.MAX_ENTRIES ||
            !FileChecksum.metadataEligible(manifestEntry) ||
            !manifestEntry.displayName.endsWith(".parts",ignoreCase=true) ||
            (manifestEntry.sizeBytes != null && manifestEntry.sizeBytes !in 1L..MAX.toLong())) return null
        val rows = HashMap<String,DirectoryEntry?>(listing.entries.size)
        for (entry in listing.entries) {
            if (rows.containsKey(entry.documentId)) rows[entry.documentId] = null
            else rows[entry.documentId] = entry
        }
        return rows.takeIf { it[manifestEntry.documentId] === manifestEntry }
    }

    private fun indexedPartEligible(manifestEntry: DirectoryEntry, entry: DirectoryEntry,
                                    rows: Map<String,DirectoryEntry?>, part: SplitMerge.Part): Boolean =
        entry.documentId != manifestEntry.documentId && rows[entry.documentId] === entry &&
            FileChecksum.metadataEligible(entry) && part.index in 0 until SplitMerge.MAX_PARTS &&
            part.bytes in 0L..SplitMerge.MAX_BYTES && (entry.sizeBytes == null || entry.sizeBytes == part.bytes)

    /** Advisory choices only, preserving listing order; selection and worker
     * admission must still validate the exact current row and selected index. */
    fun candidateRows(manifestEntry: DirectoryEntry, listing: DirectoryResult.Entries,
                      manifest: SplitMerge.Manifest): List<DirectoryEntry> {
        val rows = uniqueRows(manifestEntry,listing) ?: return emptyList()
        val parts = manifest.parts
        if (parts.size !in 1..SplitMerge.MAX_PARTS ||
            parts.any { it.index !in 0 until SplitMerge.MAX_PARTS || it.bytes !in 0L..SplitMerge.MAX_BYTES })
            return emptyList()
        val lengths = parts.map { it.bytes }.toSet()
        return listing.entries.filter { entry ->
            entry.documentId != manifestEntry.documentId && rows[entry.documentId] === entry &&
                FileChecksum.metadataEligible(entry) && (entry.sizeBytes == null || entry.sizeBytes in lengths)
        }
    }

    /** No automatic file resolution, duplicate row reuse or incomplete mapping. */
    fun setEligible(manifestEntry: DirectoryEntry, entries: List<DirectoryEntry>,
                    listing: DirectoryResult.Entries, manifest: SplitMerge.Manifest): Boolean {
        val parts = manifest.parts
        if (entries.size != parts.size || entries.size !in 1..SplitMerge.MAX_PARTS) return false
        val rows = uniqueRows(manifestEntry,listing) ?: return false
        val used = HashSet<String>(entries.size)
        return parts.indices.all {
            used.add(entries[it].documentId) && indexedPartEligible(manifestEntry,entries[it],rows,parts[it])
        }
    }

    /** Consume each row only inside its own verified scope; a late scope failure
     * invalidates the entire observation. No output or retained byte content. */
    fun verifySetObserved(manifestEntry: DirectoryEntry, entries: List<DirectoryEntry>,
                          listing: DirectoryResult.Entries, manifest: SplitMerge.Manifest,
                          withRow: (DirectoryEntry, (Long?, () -> InputStream, () -> Boolean) -> Unit) -> Unit,
                          cancelled: () -> Boolean = { false }): Boolean {
        val adapter = orderedAdapter(manifestEntry,entries,listing,manifest,withRow)
        return SplitMerge.verifyParts(manifest,adapter,cancelled)
    }

    /** Internal journal-owned merge only. No UI or external publication authority.
     * Reuse the exact admission and per-row observation contract. */
    fun stageSetObserved(manifestEntry: DirectoryEntry, entries: List<DirectoryEntry>,
                         listing: DirectoryResult.Entries, manifest: SplitMerge.Manifest,
                         stager: PrivateCopyStager, id: java.util.UUID, sources: MergeSourceExclusion,
                         withRow: (DirectoryEntry, (Long?, () -> InputStream, () -> Boolean) -> Unit) -> Unit,
                         cancelled: () -> Boolean = { false },
                         progress: (TransferProgress) -> Unit = {}): PrivateStageReceipt {
        val adapter = orderedAdapter(manifestEntry,entries,listing,manifest,withRow)
        return stager.stageMergedPartsObserved(id,manifest,sources,adapter,progress,cancelled)
    }

    private fun orderedAdapter(manifestEntry: DirectoryEntry, entries: List<DirectoryEntry>,
                               listing: DirectoryResult.Entries, manifest: SplitMerge.Manifest,
                               withRow: (DirectoryEntry, (Long?, () -> InputStream, () -> Boolean) -> Unit) -> Unit):
                               (Int, (() -> InputStream, () -> Boolean) -> Unit) -> Unit {
        SplitMerge.encode(manifest)
        val selected = entries.toList()
        if (!setEligible(manifestEntry,selected,listing,manifest))
            throw IOException("Incomplete or ambiguous part mapping")
        val parts = manifest.parts
        return { index, consume ->
            val entry = selected[index]
            withRow(entry) { size, open, stopped ->
                if ((entry.sizeBytes != null && entry.sizeBytes != size) ||
                    (size != null && size != parts[index].bytes))
                    throw IOException("Part observation length changed")
                consume(open,stopped)
            }
        }
    }

    fun readObserved(entry: DirectoryEntry, listing: DirectoryResult.Entries,
                     observedSize: Long?, open: () -> InputStream,
                     cancelled: () -> Boolean = { false }): SplitMerge.Manifest {
        if (!eligible(entry,listing) ||
            (entry.sizeBytes != null && entry.sizeBytes != observedSize) ||
            (observedSize != null && observedSize !in 1L..MAX.toLong()))
            throw IOException("Unsupported manifest observation")
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        val bytes = ByteArray(MAX+1)
        try {
            check()
            var size = 0
            open().use { input ->
                while (size < bytes.size) {
                    check()
                    val remaining = bytes.size-size
                    val n = input.read(bytes,size,remaining)
                    check()
                    if (n == -1) break
                    if (n !in 1..remaining) throw IOException("Invalid manifest stream")
                    size += n
                }
            }
            check()
            if (size !in 1..MAX || (observedSize != null && size.toLong() != observedSize))
                throw IOException("Manifest length mismatch")
            if ((0 until size).any { bytes[it].toInt() != 10 && bytes[it].toInt() !in 32..126 })
                throw IOException("Manifest is not canonical ASCII")
            val text = String(bytes,0,size,Charsets.US_ASCII)
            val manifest = SplitMerge.decode(text)
            if (SplitMerge.encode(manifest) != text) throw IOException("Noncanonical manifest")
            check()
            return manifest
        } finally { bytes.fill(0) }
    }
}
