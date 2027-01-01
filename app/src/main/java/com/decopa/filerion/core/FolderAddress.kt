package com.decopa.filerion.core

/** Typed literal child selectors within a granted tree. Never construct provider IDs from names. */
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

    const val MAX_SEGMENTS = 8
    const val MAX_PATH_CHARS = MAX_SEGMENTS*(DestinationNamePolicy.MAX_UTF8_BYTES+1)-1
    const val MAX_MILLIS = 8000L

    fun segments(address: String): List<String>? {
        if (address.length !in 1..MAX_PATH_CHARS) return null
        val parts = address.split('/')
        return parts.takeIf { it.size in 1..MAX_SEGMENTS &&
            it.all { name -> DestinationNamePolicy.rejection(name) == null } }
    }

    sealed interface PathResult {
        data class Found(val trail: FolderTrail,val listing: DirectoryResult.Entries): PathResult {
            /** Recheck the start and every newly traversed parent/child scope.
             * Permission observations are not an atomic provider topology lease. */
            fun grantsPresent(start: FolderTrail,granted: (FolderTrail) -> Boolean): Boolean {
                if (start.depth > trail.depth ||
                    trail.ancestor(start.depth)?.sameIdentityPath(start) != true ||
                    trail.depth-start.depth !in 1..MAX_SEGMENTS) return false
                return (start.depth..trail.depth).all { depth ->
                    granted(requireNotNull(trail.ancestor(depth)))
                }
            }
        }
        data class Rejected(val reason: Result.Rejected): PathResult
    }

    /** First child must still match the original observed identity/metadata.
     * Later children are chosen by exact raw name from fresh complete listings.
     * No intermediate trail is published; the destination itself must be readable. */
    fun resolvePath(current: FolderTrail,observed: DirectoryResult.Entries,address: String,
                    cancelled: () -> Boolean,timedOut: () -> Boolean,
                    list: (FolderTrail) -> DirectoryResult): PathResult {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted)
                throw java.io.InterruptedIOException("Address cancelled")
            if (timedOut()) throw java.io.IOException("Address time bound")
        }
        fun read(trail: FolderTrail): DirectoryResult.Entries {
            check()
            val result = list(trail)
            check()
            return when (result) {
                is DirectoryResult.Entries -> result
                is DirectoryResult.Failure -> when (result.reason) {
                    ListingFailure.DENIED -> throw SecurityException("Address scope denied")
                    ListingFailure.CANCELLED -> throw java.io.InterruptedIOException("Address cancelled")
                    else -> throw java.io.IOException("Address listing unavailable")
                }
            }
        }
        check()
        val names = segments(address) ?: return PathResult.Rejected(Result.Rejected.INVALID_NAME)
        if (current.depth+names.size > FolderTrail.MAX_DEPTH)
            return PathResult.Rejected(Result.Rejected.BLOCKED)
        val first = when (val initial = resolve(current,observed,names.first())) {
            is Result.Found -> requireNotNull(initial.trail.frameAt(current.depth))
            is Result.Rejected -> return PathResult.Rejected(initial)
        }
        var trail = current
        var listing = read(trail)
        for ((index,name) in names.withIndex()) {
            check()
            val next = when (val resolved = resolve(trail,listing,name)) {
                is Result.Found -> resolved.trail
                is Result.Rejected -> return PathResult.Rejected(resolved)
            }
            if (index == 0) {
                val fresh = requireNotNull(next.frameAt(current.depth))
                if (!first.matchesKnownMetadata(fresh)) return PathResult.Rejected(Result.Rejected.BLOCKED)
            }
            trail = next
            listing = read(trail)
        }
        check()
        return PathResult.Found(trail,listing)
    }

    fun pathOverflowReplacement(remaining: Int,inserted: Int): String? {
        require(remaining in 0..MAX_PATH_CHARS+1 && inserted >= 0)
        if (inserted <= MAX_PATH_CHARS-remaining) return null
        return if (remaining <= MAX_PATH_CHARS) "\\" else ""
    }

    /** Preserve an invalid visible marker rather than truncating a pasted address. */
    fun overflowReplacement(remaining: Int, inserted: Int): String? {
        val max = DestinationNamePolicy.MAX_UTF8_BYTES
        require(remaining in 0..max+1 && inserted >= 0)
        if (inserted <= max-remaining) return null
        return if (remaining <= max) "\\" else ""
    }
}
