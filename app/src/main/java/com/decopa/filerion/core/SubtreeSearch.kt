package com.decopa.filerion.core

import java.io.IOException
import java.io.InterruptedIOException
import java.util.Locale

/** Foreground-only literal name search. No content, index, persistence or mutation.
 * Hits are advisory observations; opening a location must query that folder again. */
internal object SubtreeSearch {
    const val MAX_HITS = 64
    data class Hit(val parent: FolderTrail, val entry: DirectoryEntry)
    data class Report(val hits: List<Hit>, val queriedFolders: Int,
                      val observedRows: Int, val complete: Boolean)

    fun scan(start: FolderTrail, query: String, cancelled: () -> Boolean,
             timedOut: () -> Boolean, admitted: (Hit) -> Boolean,
             list: (FolderTrail) -> DirectoryResult, locale: Locale = Locale.getDefault()): Report {
        if (query.length > EntryView.MAX_QUERY_CHARS || query.isBlank())
            throw IOException("Invalid search query")
        val needle = query.trim().lowercase(locale)
        val hits = ArrayList<Hit>(MAX_HITS)
        val walked = SubtreeAnalysis.walk(start,cancelled,timedOut,list) { folder,entry ->
            if (!DisplayLabel.safe(entry.displayName).lowercase(locale).contains(needle)) true
            else {
                // The 65th matching row establishes clipping without retaining it.
                if (hits.size == MAX_HITS) false
                else {
                    val hit = Hit(folder,entry)
                    if (!admitted(hit)) throw SecurityException("Search result grant denied")
                    hits.add(hit)
                    true
                }
            }
        }
        if (cancelled() || Thread.currentThread().isInterrupted)
            throw InterruptedIOException("Search cancelled")
        return Report(hits.toList(),walked.queriedFolders,walked.observedRows,walked.complete)
    }
}
