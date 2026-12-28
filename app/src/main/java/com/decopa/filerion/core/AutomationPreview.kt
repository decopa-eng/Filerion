package com.decopa.filerion.core

import java.util.Collections

/** Declarative, immediate-folder metadata review only. No scheduling, I/O,
 * executable action, file locator, mutation authority or persisted rule. */
internal object AutomationPreview {
    const val MAX_MATCHES = 32
    const val MAX_LABEL_CHARS = 160
    const val MAX_TOTAL_BYTES = 128L * 1024 * 1024
    data class Rule(val version: Int, val minBytes: Long, val maxBytes: Long) {
        init {
            require(version == 1 && minBytes >= 0 && maxBytes >= minBytes &&
                maxBytes <= ExportPolicy.MAX_BYTES)
        }
    }
    data class Match(val label: String, val bytes: Long)
    enum class Block { INCOMPLETE, INVALID_LISTING, QUOTA }
    sealed interface Result {
        data class Blocked(val reason: Block) : Result
        class Review internal constructor(matches: List<Match>, val totalBytes: Long,
                                          val uncertain: Int) : Result {
            val matches: List<Match> = Collections.unmodifiableList(ArrayList(matches))
        }
    }

    private fun boundedLabel(name: String): String {
        val safe = DisplayLabel.safe(name)
        if (safe.length <= MAX_LABEL_CHARS) return safe
        var end = MAX_LABEL_CHARS - 1
        if (Character.isHighSurrogate(safe[end-1])) end--
        return safe.substring(0,end)+"…"
    }

    fun evaluate(rule: Rule, listing: DirectoryResult.Entries): Result {
        if (!listing.complete) return Result.Blocked(Block.INCOMPLETE)
        val entries = listing.entries
        if (entries.size > DirectoryListing.MAX_ENTRIES) return Result.Blocked(Block.INVALID_LISTING)
        val ids = HashSet<String>()
        val matches = ArrayList<Match>()
        var total = 0L
        var uncertain = 0
        for (entry in entries) {
            if (!ids.add(entry.documentId)) return Result.Blocked(Block.INVALID_LISTING)
            if (entry.isDirectory) continue
            val size = entry.sizeBytes
            if (StorageAnalysis.kindOf(entry) == null || size == null) {
                uncertain++
                continue
            }
            if (size !in rule.minBytes..rule.maxBytes) continue
            if (matches.size >= MAX_MATCHES || size > MAX_TOTAL_BYTES-total)
                return Result.Blocked(Block.QUOTA)
            total += size
            matches.add(Match(boundedLabel(entry.displayName),size))
        }
        return Result.Review(matches,total,uncertain)
    }
}
