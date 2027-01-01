package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException

/** Bounded linear byte search, including overlaps and chunk boundaries.
 * No seek, edit, indexing, raw byte retention or whole-file identity claim. */
internal object BinarySearch {
    const val MAX_BYTES = 1024 * 1024
    const val MAX_PATTERN_BYTES = 32
    const val MAX_OFFSETS = 128
    private const val CHUNK = 16 * 1024
    data class Result(val bytes: Int,val count: Int,val offsets: List<Int>,val partial: Boolean)

    private fun digit(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch-'0'
        in 'a'..'f' -> ch-'a'+10
        in 'A'..'F' -> ch-'A'+10
        else -> -1
    }
    private fun parse(value: String): ByteArray? {
        if (value.length !in 2..EntryView.MAX_QUERY_CHARS) return null
        val bytes = ByteArray(MAX_PATTERN_BYTES)
        try {
            var count = 0
            var high = -1
            for (ch in value) {
                if (ch == ' ' && high == -1) continue
                val nibble = digit(ch)
                if (nibble < 0) return null
                if (high == -1) high = nibble
                else {
                    if (count == MAX_PATTERN_BYTES) return null
                    bytes[count++] = ((high shl 4) or nibble).toByte()
                    high = -1
                }
            }
            return if (high == -1 && count > 0) bytes.copyOf(count) else null
        } finally { bytes.fill(0) }
    }
    fun validPattern(value: String): Boolean = parse(value)?.let { it.fill(0); true } ?: false

    fun scan(value: String,expectedBytes: Long?,open: () -> InputStream,
             cancelled: () -> Boolean): Result {
        if (expectedBytes != null && expectedBytes < 0) throw IOException("Invalid binary length")
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted)
                throw InterruptedIOException("Binary search cancelled")
        }
        check()
        val pattern = parse(value) ?: throw IOException("Invalid byte pattern")
        val prefix = IntArray(pattern.size)
        val buffer = ByteArray(CHUNK)
        try {
            var matched = 0
            for (i in 1 until pattern.size) {
                while (matched > 0 && pattern[i] != pattern[matched]) matched = prefix[matched-1]
                if (pattern[i] == pattern[matched]) matched++
                prefix[i] = matched
            }
            matched = 0
            var observed = 0
            var count = 0
            val offsets = ArrayList<Int>(MAX_OFFSETS)
            val limit = (expectedBytes?.coerceAtMost(MAX_BYTES.toLong())?.toInt() ?: MAX_BYTES)+1
            open().use { input ->
                while (observed < limit) {
                    check()
                    val request = minOf(buffer.size,limit-observed)
                    val n = input.read(buffer,0,request)
                    check()
                    if (n == -1) break
                    if (n <= 0 || n > request) throw IOException("Invalid binary stream progress")
                    val searchable = minOf(n,MAX_BYTES-observed)
                    for (i in 0 until searchable) {
                        val byte = buffer[i]
                        while (matched > 0 && byte != pattern[matched]) matched = prefix[matched-1]
                        if (byte == pattern[matched]) matched++
                        if (matched == pattern.size) {
                            count++
                            if (offsets.size < MAX_OFFSETS)
                                offsets.add(observed+i-pattern.size+1)
                            matched = prefix[matched-1]
                        }
                    }
                    observed += n
                }
            }
            check()
            if (expectedBytes != null && observed.toLong() != minOf(expectedBytes,limit.toLong()))
                throw IOException("Binary search length changed")
            return Result(minOf(observed,MAX_BYTES),count,offsets.toList(),observed>MAX_BYTES)
        } finally {
            pattern.fill(0)
            buffer.fill(0)
            prefix.fill(0)
        }
    }
}
