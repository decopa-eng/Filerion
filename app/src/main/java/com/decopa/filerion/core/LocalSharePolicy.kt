package com.decopa.filerion.core

/** Explicit read-only system sharing of exact observed non-folder documents.
 * The MIME is a routing hint, not content validation or delivery evidence. */
internal object LocalSharePolicy {
    const val MAX_FILES = 8

    fun mime(chosen: List<DirectoryEntry>,listing: DirectoryResult.Entries): String? {
        if (chosen.size !in 1..MAX_FILES || chosen.map { it.documentId }.toSet().size != chosen.size) return null
        val types = ArrayList<String>(chosen.size)
        for (entry in chosen) {
            if (!entry.rawFileCandidate || !DirectoryListing.containsUniqueRow(entry,listing)) return null
            val mime = entry.mimeType ?: return null
            if (!ExportPolicy.validMime(mime)) return null
            types.add(mime)
        }
        if (types.all { it == types.first() }) return types.first()
        val group = types.first().substringBefore('/')
        return if (types.all { it.substringBefore('/') == group }) "$group/*" else "*/*"
    }
}
