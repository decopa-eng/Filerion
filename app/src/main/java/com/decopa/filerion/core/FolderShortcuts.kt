package com.decopa.filerion.core

import java.io.IOException
import java.io.InterruptedIOException

/** Foreground-only, main-thread-owned shortcuts for one exact live tab identity.
 * No persisted names, URI grants, automatic relinking or cached directory listings. */
internal class FolderShortcuts {
    class Shortcut internal constructor(val tabId: Long, val trail: FolderTrail)
    enum class Change { ADDED, REMOVED, LIMIT, UNSUPPORTED }
    private val saved = ArrayList<Shortcut>(MAX_SHORTCUTS)

    fun items(tabId: Long): List<Shortcut> = saved.filter { it.tabId == tabId }
    fun contains(shortcut: Shortcut): Boolean = saved.any { it === shortcut }
    fun has(tabId: Long, trail: FolderTrail): Boolean =
        saved.any { it.tabId == tabId && it.trail.sameIdentityPath(trail) }

    fun toggle(tabId: Long, trail: FolderTrail): Change {
        if (trail.depth !in 1..MAX_DEPTH) return Change.UNSUPPORTED
        val existing = saved.firstOrNull { it.tabId == tabId && it.trail.sameIdentityPath(trail) }
        if (existing != null) {
            saved.remove(existing)
            return Change.REMOVED
        }
        if (saved.size >= MAX_SHORTCUTS) return Change.LIMIT
        saved.add(Shortcut(tabId,trail))
        return Change.ADDED
    }

    fun remove(shortcut: Shortcut) { saved.removeAll { it === shortcut } }
    fun clearTab(tabId: Long) { saved.removeAll { it.tabId == tabId } }
    fun clear() { saved.clear() }

    companion object {
        const val MAX_SHORTCUTS = 16
        const val MAX_DEPTH = 16
        const val MAX_MILLIS = 5000L

        /** Reobserve each parent using its original opaque identity. No name fallback,
         * no partial listing or changed known metadata accepted. The caller checks
         * grant, live tab and epoch again before using the returned fresh trail. */
        fun reobserve(shortcut: Shortcut, cancelled: () -> Boolean, timedOut: () -> Boolean,
                      list: (FolderTrail) -> DirectoryResult): FolderTrail {
            fun check() {
                if (cancelled() || Thread.currentThread().isInterrupted)
                    throw InterruptedIOException("Shortcut cancelled")
                if (timedOut()) throw IOException("Shortcut time limit")
            }
            val target = shortcut.trail
            if (target.depth !in 1..MAX_DEPTH) throw IOException("Unsupported shortcut depth")
            var fresh = FolderTrail.root()
            for (index in 0 until target.depth) {
                check()
                val original = target.frameAt(index) ?: throw IOException("Missing shortcut frame")
                val observed = when (val result = list(fresh)) {
                    is DirectoryResult.Entries -> result
                    is DirectoryResult.Failure -> when (result.reason) {
                        ListingFailure.DENIED -> throw SecurityException("Shortcut scope denied")
                        ListingFailure.CANCELLED -> throw InterruptedIOException("Shortcut cancelled")
                        else -> throw IOException("Shortcut unavailable")
                    }
                }
                check()
                if (!observed.complete || observed.entries.size > DirectoryListing.MAX_ENTRIES)
                    throw IOException("Incomplete shortcut parent")
                val row = observed.entries.singleOrNull { it.documentId == original.documentId }
                    ?: throw IOException("Missing or ambiguous shortcut identity")
                if (!row.isDirectory || !original.matchesKnownMetadata(row))
                    throw IOException("Shortcut metadata changed")
                fresh = fresh.enter(row,observed) ?: throw IOException("Invalid shortcut ancestry")
            }
            check()
            return fresh
        }
    }
}
