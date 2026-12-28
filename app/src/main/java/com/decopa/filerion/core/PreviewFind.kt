package com.decopa.filerion.core

/** Search the displayed, sanitized preview, not raw file bytes or a folder index. */
internal object PreviewFind {
    const val MAX_HIGHLIGHTS = 128
    data class Hit(val start: Int, val end: Int)
    data class Result(val count: Int, val highlights: List<Hit>, val partial: Boolean)

    fun find(preview: TextPreview, query: String): Result? {
        if (preview.text.length > PlainTextPreview.MAX_CHARS ||
            query.isEmpty() || query.length > EntryView.MAX_QUERY_CHARS) return null
        var i = 0
        while (i < query.length) {
            val ch = query[i++]
            if (ch.isISOControl()) return null
            if (ch.isHighSurrogate()) {
                if (i >= query.length || !query[i].isLowSurrogate()) return null
                i++
            } else if (ch.isLowSurrogate()) return null
        }
        var count = 0
        var from = 0
        val hits = ArrayList<Hit>(MAX_HIGHLIGHTS)
        // Literal, case-sensitive, non-overlapping matches. Exact displayed
        // offsets remain valid for supplementary Unicode characters.
        while (from <= preview.text.length - query.length) {
            val start = preview.text.indexOf(query,from)
            if (start < 0) break
            val end = start + query.length
            count++
            if (hits.size < MAX_HIGHLIGHTS) hits.add(Hit(start,end))
            from = end
        }
        return Result(count,hits.toList(),preview.truncated)
    }
}
