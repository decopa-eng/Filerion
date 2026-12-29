package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream

/** Complete bounded UTF-8 text with explicit comma or semicolon separator. No formula evaluation,
 * header inference, conversion, spreadsheet execution or persistent content. */
internal object CsvPreview {
    const val MAX_ROWS = 128
    const val MAX_COLUMNS = 16
    private val mimes = setOf("text/csv","application/csv","text/plain","application/octet-stream")
    enum class Separator(val character: Char) { COMMA(','), SEMICOLON(';') }
    data class Observation(val rows: List<List<String>>, val columns: Int, val separator: Separator, val sourceSha256: String)

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        entry.displayName.endsWith(".csv",ignoreCase=true) && entry.mimeType in mimes &&
            FileChecksum.eligible(entry,listing) &&
            (entry.sizeBytes == null || entry.sizeBytes in 1L..PlainTextPreview.MAX_BYTES.toLong())

    fun readObserved(entry: DirectoryEntry, listing: DirectoryResult.Entries, observedSize: Long?,
                     open: () -> InputStream, cancelled: () -> Boolean = { false }): Observation =
        readWithSeparator(entry,listing,observedSize,Separator.COMMA,open,cancelled)

    fun readWithSeparator(entry: DirectoryEntry, listing: DirectoryResult.Entries, observedSize: Long?,
                          separator: Separator, open: () -> InputStream,
                          cancelled: () -> Boolean = { false }): Observation {
        if (!eligible(entry,listing) || (entry.sizeBytes != null && entry.sizeBytes != observedSize) ||
            (observedSize != null && observedSize !in 1L..PlainTextPreview.MAX_BYTES.toLong()))
            throw IOException("Unsupported CSV request")
        val digest = StructuredPreviewDigest(open)
        val preview = PlainTextPreview.readObserved(digest::open,observedSize,cancelled)
        if (preview.truncated || preview.text.isEmpty()) throw IOException("Incomplete or empty CSV")
        return parse(preview.text,separator,digest.finish(),cancelled)
    }

    private fun parse(text: String, separator: Separator, sourceSha256: String, cancelled: () -> Boolean): Observation {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        fun invalid(): Nothing = throw IOException("Unsupported CSV syntax or limits")
        val rows = ArrayList<List<String>>()
        val row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var closedQuote = false
        var started = false
        var columns = 0
        fun finishField() {
            if (row.size == MAX_COLUMNS) invalid()
            row.add(field.toString())
            field.setLength(0)
            quoted = false
            closedQuote = false
            started = false
        }
        fun finishRow() {
            finishField()
            if (rows.size == MAX_ROWS) invalid()
            if (columns == 0) columns = row.size
            if (row.size != columns) invalid()
            rows.add(row.toList())
            row.clear()
        }
        var i = 0
        while (i < text.length) {
            check()
            val c = text[i++]
            if (quoted) {
                if (c == '"') {
                    if (i < text.length && text[i] == '"') { field.append('"'); i++ }
                    else { quoted = false; closedQuote = true }
                } else field.append(c)
                continue
            }
            when (c) {
                separator.character -> finishField()
                '\r','\n' -> {
                    if (c == '\r') {
                        if (i == text.length || text[i] != '\n') invalid()
                        i++
                    }
                    finishRow()
                }
                '"' -> {
                    if (started || closedQuote) invalid()
                    started = true
                    quoted = true
                }
                else -> {
                    if (closedQuote) invalid()
                    started = true
                    field.append(c)
                }
            }
        }
        check()
        if (quoted) invalid()
        if (started || closedQuote || row.isNotEmpty()) finishRow()
        if (rows.isEmpty()) invalid()
        return Observation(rows.toList(),columns,separator,sourceSha256)
    }

    /** Quote each cell and escape visual separators inside the field. */
    fun displayCell(value: String): String = buildString {
        append('"')
        for (c in value) when (c) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> append(c)
        }
        append('"')
    }
}
