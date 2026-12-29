package com.decopa.filerion.core

import java.math.BigInteger

enum class EntryKind { FOLDER, FILE, UNKNOWN }

/** Snapshot-only display model. No provider access, paths or object authority. */
data class EntryProperties(val name: String, val kind: EntryKind,
                           val mime: String?, val bytes: Long?, val modifiedMillis: Long?) {
    companion object {
        fun from(entry: DirectoryEntry, listing: DirectoryResult.Entries): EntryProperties? {
            if (!DirectoryListing.containsUniqueRow(entry,listing)) return null
            val kind = when {
                entry.isDirectory -> EntryKind.FOLDER
                StorageAnalysis.kindOf(entry) == null -> EntryKind.UNKNOWN
                else -> EntryKind.FILE
            }
            return EntryProperties(DisplayLabel.safe(entry.displayName), kind,
                entry.mimeType?.let(DisplayLabel::safe),
                entry.sizeBytes.takeIf { kind == EntryKind.FILE },
                entry.modifiedMillis?.takeIf { it > 0 })
        }
    }
}

/** Loaded, immediate-child metadata only; never a recursive directory total. */
data class FolderSummary(val folders: Int, val files: Int, val unknownKind: Int,
                         val unknownFileSizes: Int, val knownFileBytes: BigInteger,
                         val complete: Boolean) {
    companion object {
        fun from(listing: DirectoryResult.Entries): FolderSummary {
            require(listing.entries.size <= DirectoryListing.MAX_ENTRIES)
            var folders = 0
            var files = 0
            var unknown = 0
            var missing = 0
            var bytes = BigInteger.ZERO
            for (entry in listing.entries) {
                when {
                    entry.isDirectory -> folders++
                    StorageAnalysis.kindOf(entry) == null -> unknown++
                    else -> {
                        files++
                        val size = entry.sizeBytes
                        if (size == null) missing++
                        else bytes = bytes.add(BigInteger.valueOf(size))
                    }
                }
            }
            return FolderSummary(folders, files, unknown, missing, bytes, listing.complete)
        }
    }
}
