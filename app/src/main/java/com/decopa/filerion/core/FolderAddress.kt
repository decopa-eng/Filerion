package com.decopa.filerion.core

/** A typed child name is a selector within one observed listing, never a URI or path. */
internal object FolderAddress {
    sealed interface Result {
        data class Found(val trail: FolderTrail) : Result
        enum class Rejected : Result { INVALID_NAME, INCOMPLETE, AMBIGUOUS, NOT_FOUND, BLOCKED }
    }

    fun resolve(current: FolderTrail, snapshot: DirectoryResult.Entries, name: String): Result {
        if (DestinationNamePolicy.rejection(name) != null) return Result.Rejected.INVALID_NAME
        if (!snapshot.complete || snapshot.entries.size > DirectoryListing.MAX_ENTRIES)
            return Result.Rejected.INCOMPLETE
        val key = DestinationNamePolicy.key(name)
        val seen = HashSet<String>()
        var candidate: DirectoryEntry? = null
        for (row in snapshot.entries) {
            if (!seen.add(row.documentId)) return Result.Rejected.AMBIGUOUS
            if (DestinationNamePolicy.key(row.displayName) == key) {
                if (candidate != null) return Result.Rejected.AMBIGUOUS
                candidate = row
            }
        }
        val entry = candidate ?: return Result.Rejected.NOT_FOUND
        if (entry.displayName != name || !entry.isDirectory) return Result.Rejected.NOT_FOUND
        val next = current.enter(entry,snapshot) ?: return Result.Rejected.BLOCKED
        return Result.Found(next)
    }

    /** Preserve an invalid visible marker rather than truncating a pasted address. */
    fun overflowReplacement(remaining: Int, inserted: Int): String? {
        val max = DestinationNamePolicy.MAX_UTF8_BYTES
        require(remaining in 0..max+1 && inserted >= 0)
        if (inserted <= max-remaining) return null
        return if (remaining <= max) "\\" else ""
    }
}
