package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream

/** Bounded syntax-only JSON formatting. Preserve lexical values, order and
 * duplicate members; no semantic conversion, schema validation or execution. */
internal object JsonPreview {
    const val MAX_DEPTH = 16
    const val MAX_VALUES = 512
    const val MAX_OUTPUT = 64 * 1024
    private val mimes = setOf("application/json","text/plain","application/octet-stream")
    data class Observation(val text: String, val values: Int, val sourceSha256: String)

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        entry.displayName.endsWith(".json",ignoreCase=true) && entry.mimeType in mimes &&
            FileChecksum.eligible(entry,listing) &&
            (entry.sizeBytes == null || entry.sizeBytes in 1L..TextDraftPolicy.MAX_BYTES.toLong())

    fun readObserved(entry: DirectoryEntry, listing: DirectoryResult.Entries, observedSize: Long?,
                     open: () -> InputStream, cancelled: () -> Boolean = { false }): Observation {
        if (!eligible(entry,listing) || (entry.sizeBytes != null && entry.sizeBytes != observedSize) ||
            (observedSize != null && observedSize !in 1L..TextDraftPolicy.MAX_BYTES.toLong()))
            throw IOException("Unsupported JSON request")
        val digest = StructuredPreviewDigest(open)
        val text = TextDraftPolicy.read(digest::open,observedSize,cancelled).original
        return Formatter(text,cancelled).format(digest.finish())
    }

    private class Formatter(private val source: String, private val cancelled: () -> Boolean) {
        private var pos = 0
        private var values = 0
        private val out = StringBuilder(source.length)
        private fun invalid(): Nothing = throw IOException("Invalid JSON syntax or preview limit")
        private fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        private fun peek(): Char? = source.getOrNull(pos)
        private fun whitespace() {
            while (peek() == ' ' || peek() == '\t' || peek() == '\r' || peek() == '\n') {
                check()
                pos++
            }
        }
        private fun append(s: String) {
            if (s.length > MAX_OUTPUT-out.length) invalid()
            out.append(s)
        }
        private fun take(c: Char): Boolean {
            whitespace()
            if (peek() != c) return false
            pos++
            return true
        }
        private fun expect(c: Char) { if (!take(c)) invalid() }
        private fun indent(depth: Int) { append("\n" + "  ".repeat(depth)) }
        private fun token(start: Int) {
            // Validate original syntax before applying display-only safety.
            append(buildString(pos-start) {
                for (index in start until pos) append(DisplayLabel.safeChar(source[index]))
            })
        }
        private fun string() {
            whitespace()
            val start = pos
            if (peek() != '"') invalid()
            pos++
            while (pos < source.length) {
                check()
                val c = source[pos++]
                if (c == '"') { token(start); return }
                if (c.code < 32) invalid()
                if (c != '\\') continue
                val escape = peek() ?: invalid()
                pos++
                if (escape == 'u') {
                    repeat(4) {
                        val digit = peek() ?: invalid()
                        if (digit !in '0'..'9' && digit !in 'a'..'f' && digit !in 'A'..'F') invalid()
                        pos++
                    }
                } else if (escape !in "\"\\/bfnrt") invalid()
            }
            invalid()
        }
        private fun digits(): Boolean {
            val start = pos
            while (peek()?.let { it in '0'..'9' } == true) { check(); pos++ }
            return pos != start
        }
        private fun number() {
            val start = pos
            if (peek() == '-') pos++
            when (peek() ?: invalid()) {
                '0' -> pos++
                in '1'..'9' -> if (!digits()) invalid()
                else -> invalid()
            }
            if (peek() == '.') { pos++; if (!digits()) invalid() }
            if (peek() == 'e' || peek() == 'E') {
                pos++
                if (peek() == '+' || peek() == '-') pos++
                if (!digits()) invalid()
            }
            token(start)
        }
        private fun literal(s: String) {
            if (!source.startsWith(s,pos)) invalid()
            pos += s.length
            append(s)
        }
        private fun container(depth: Int, objectMode: Boolean) {
            if (depth >= MAX_DEPTH) invalid()
            val end = if (objectMode) '}' else ']'
            pos++
            append(if (objectMode) "{" else "[")
            if (take(end)) { append(end.toString()); return }
            while (true) {
                check()
                indent(depth+1)
                if (objectMode) { string(); expect(':'); append(": ") }
                value(depth+1)
                if (take(end)) { indent(depth); append(end.toString()); return }
                expect(',')
                append(",")
            }
        }
        private fun value(depth: Int) {
            check()
            whitespace()
            if (++values > MAX_VALUES) invalid()
            when (peek() ?: invalid()) {
                '{' -> container(depth,true)
                '[' -> container(depth,false)
                '"' -> string()
                't' -> literal("true")
                'f' -> literal("false")
                'n' -> literal("null")
                '-', in '0'..'9' -> number()
                else -> invalid()
            }
        }
        fun format(sourceSha256: String): Observation {
            value(0)
            whitespace()
            check()
            if (pos != source.length) invalid()
            return Observation(out.toString(),values,sourceSha256)
        }
    }
}
