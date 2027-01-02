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
            !DirectoryListing.containsUniqueRow(entry,listing)) return null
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

/** Bounded opaque tree read identities; provider containment remains a live
 * observation, not a proof of direct parenthood or immutable topology. */
internal class TreeReadScope private constructor(val root: String, val target: String, val parent: String,
                                                private val listingAncestor: String? = null) {
    /** Unique opaque document identities whose grants are needed. */
    val documentIds: List<String> = listOfNotNull(root,parent,target,listingAncestor).distinct()
    /** Local permission observation only; no provider containment query.
     * Reuse at UI delivery after a verified worker observation. */
    fun grantsPresent(treeGranted: () -> Boolean, documentGranted: (String) -> Boolean): Boolean =
        treeGranted() && documentIds.all(documentGranted)

    fun permits(treeGranted: () -> Boolean, documentGranted: (String) -> Boolean,
                childOf: (String,String) -> Boolean): Boolean {
        fun grants(): Boolean = grantsPresent(treeGranted,documentGranted)
        if (!grants()) return false
        if (target == root) return true
        // The listing was observed under a particular ancestor. If the
        // folder is no longer within it, its retained row is stale even
        // when the file and folder remain somewhere inside the tree.
        if (listingAncestor != null && listingAncestor != root) {
            if (!childOf(root,listingAncestor)) return false
            if (!grants() || !childOf(listingAncestor,parent)) return false
            if (!grants()) return false
        }
        if (parent != root && !childOf(root,parent)) return false
        if (!grants() || !childOf(root,target)) return false
        if (parent != root && (!grants() || !childOf(parent,target))) return false
        return grants()
    }

    companion object {
        fun observedRow(authority: String?,root: String,documentId: String,parentId: String?,
                        listing: TreeListingIdentity?): TreeReadScope? {
            val scope = resolve(root,documentId,parentId) ?: return null
            val identity = listing ?: return null
            if (!identity.matchesFolder(authority,root,scope.parent) ||
                identity.parentId == scope.target) return null
            return TreeReadScope(root,scope.target,scope.parent,identity.parentId)
        }

        fun resolve(root: String, documentId: String?, parentId: String?): TreeReadScope? {
            fun valid(id: String) = id.isNotBlank() && id.length <= 4096
            if (!valid(root) || (documentId == null && parentId != null)) return null
            val target = documentId ?: root
            val parent = parentId ?: root
            if (!valid(target) || !valid(parent) ||
                (documentId != null && target == root) ||
                (target != root && parent == target)) return null
            return TreeReadScope(root,target,parent)
        }
    }
}
