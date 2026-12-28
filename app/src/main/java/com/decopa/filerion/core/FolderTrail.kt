package com.decopa.filerion.core

/** Opaque provider IDs, never constructed from display names or filesystem paths. */
class FolderTrail private constructor(private val frames: List<DirectoryEntry>) {
    val currentId: String? get() = frames.lastOrNull()?.documentId
    val currentName: String? get() = frames.lastOrNull()?.displayName
    val parentId: String? get() = frames.getOrNull(frames.size - 2)?.documentId
    val depth: Int get() = frames.size
    val ancestorIds: Set<String> get() = frames.map { it.documentId }.toSet()

    fun enter(entry: DirectoryEntry, listing: DirectoryResult.Entries): FolderTrail? {
        if (!entry.isDirectory || depth >= MAX_DEPTH || entry.documentId in ancestorIds ||
            listing.entries.none { it === entry }) return null
        return FolderTrail(frames + entry)
    }

    /** Display labels only; jumps resolve the retained opaque frame, never a typed path. */
    fun labels(): List<String> = frames.map { it.displayName }

    internal fun frameAt(index: Int): DirectoryEntry? = frames.getOrNull(index)
    internal fun sameIdentityPath(other: FolderTrail): Boolean =
        frames.size == other.frames.size && frames.indices.all {
            frames[it].documentId == other.frames[it].documentId
        }

    fun ancestor(depth: Int): FolderTrail? = when {
        depth !in 0..this.depth -> null
        depth == this.depth -> this
        else -> FolderTrail(frames.take(depth))
    }

    fun up(): FolderTrail? = ancestor(depth - 1)

    companion object {
        const val MAX_DEPTH = 64
        fun root() = FolderTrail(emptyList())
    }
}
