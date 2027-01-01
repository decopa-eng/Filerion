package com.decopa.filerion.core

import java.io.IOException
import java.io.InterruptedIOException

/** Explicit current-folder text preview search; no content index, recursion,
 * payload retention, hidden-tail search, or authority derived from matches. */
internal object FolderTextSearch {
    const val MAX_FILES = 32
    const val MAX_MILLIS = 5000L
    data class Hit(val entry: DirectoryEntry,val count: Int,val prefixOnly: Boolean)
    data class Report(val hits: List<Hit>,val checked: List<DirectoryEntry>,
                      val eligible: Int,val failed: Int,val prefixes: Int,val complete: Boolean)

    fun validQuery(query: String): Boolean =
        PreviewFind.find(TextPreview("",false),query) != null

    fun scan(snapshot: DirectoryResult.Entries,query: String,cancelled: () -> Boolean,
             timedOut: () -> Boolean,read: (DirectoryEntry) -> TextPreview): Report {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted)
                throw InterruptedIOException("Folder text search cancelled")
        }
        check()
        if (!validQuery(query) || snapshot.entries.size > DirectoryListing.MAX_ENTRIES ||
            snapshot.entries.map { it.documentId }.toSet().size != snapshot.entries.size)
            throw IOException("Invalid folder text search")
        val candidates = snapshot.entries.filter { it.mimeType == "text/plain" }
        val hits = ArrayList<Hit>()
        val checked = ArrayList<DirectoryEntry>()
        var failed = 0
        var prefixes = 0
        for (entry in candidates.take(MAX_FILES)) {
            check()
            if (timedOut()) break
            checked.add(entry)
            val preview = try { read(entry) }
            catch (e: InterruptedIOException) { throw e }
            catch (_: IOException) { failed++; continue }
            check()
            val match = PreviewFind.find(preview,query)
            if (match == null) { failed++; continue }
            if (match.partial) prefixes++
            if (match.count > 0) hits.add(Hit(entry,match.count,match.partial))
        }
        check()
        return Report(hits.toList(),checked.toList(),candidates.size,failed,prefixes,
            snapshot.complete && checked.size == candidates.size && failed == 0 && prefixes == 0)
    }
}
