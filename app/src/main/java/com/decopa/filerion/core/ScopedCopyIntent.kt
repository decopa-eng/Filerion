package com.decopa.filerion.core

/** Foreground-only copy intent, not an Android clipboard item or deletion
 * authority. Retain the original exact observation and observed byte digest. */
internal class ScopedCopyIntent<T : Any> private constructor(
    val tabId: Long, val root: T, val parentId: String?,
    val entry: DirectoryEntry, val snapshot: DirectoryResult.Entries,
    val evidence: StagedCopyEvidence
) {
    fun sourceOpen(tabs: List<ExplorerTab<T>>): Boolean =
        tabs.any { it.id == tabId && it.root == root }

    companion object {
        fun <T : Any> create(tab: ExplorerTab<T>,snapshot: DirectoryResult.Entries,
                            entry: DirectoryEntry,evidence: StagedCopyEvidence): ScopedCopyIntent<T>? {
            if (!ExportPolicy.eligible(entry,snapshot) || evidence.bytes > ExportPolicy.MAX_BYTES ||
                (entry.sizeBytes != null && entry.sizeBytes != evidence.bytes)) return null
            return ScopedCopyIntent(tab.id,tab.root,tab.trail.currentId,entry,snapshot,evidence)
        }
    }
}
