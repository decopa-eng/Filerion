package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream

/** Selected HEAD file only. Never resolves references as paths, reads config,
 * loads objects, executes Git, or proves that a repository exists. */
internal object GitHeadPreview {
    const val MAX_BYTES = 1024
    enum class Kind { BRANCH_REFERENCE, DETACHED_OBJECT_ID }
    data class Head(val kind: Kind, val value: String)

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        BinaryPreview.eligible(entry,listing) && entry.displayName == "HEAD" &&
            (entry.sizeBytes == null || entry.sizeBytes in 1L..MAX_BYTES.toLong())

    fun read(open: () -> InputStream, cancelled: () -> Boolean = { false }): Head =
        readObserved(open,null,cancelled)

    fun readObserved(open: () -> InputStream, expectedBytes: Long?,
                     cancelled: () -> Boolean = { false }): Head {
        if (expectedBytes != null && expectedBytes !in 1L..MAX_BYTES.toLong())
            throw IOException("Unsupported Git HEAD length")
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        fun invalid(): Nothing = throw IOException("Unsupported Git HEAD")
        check()
        val raw = ByteArray(MAX_BYTES+1)
        try {
            var count=0
            open().use { stream ->
                while (count < raw.size) {
                    check()
                    val remaining=raw.size-count
                    val n=stream.read(raw,count,remaining)
                    check()
                    if (n == -1) break
                    if (n <= 0 || n > remaining) invalid()
                    count += n
                }
            }
            check()
            if (count !in 1..MAX_BYTES || (expectedBytes != null && count.toLong() != expectedBytes)) invalid()
            // Narrow ASCII subset; avoid controls, bidi and ambiguity in UI.
            val size=if (raw[count-1] == 10.toByte()) count-1 else count
            if (size == 0 || (0 until size).any { raw[it].toInt() !in 32..126 }) invalid()
            val line=String(raw,0,size,Charsets.US_ASCII)
            val result=if (line.startsWith("ref: refs/heads/")) {
                val branch=line.removePrefix("ref: refs/heads/")
                // A deliberately narrower policy than git-check-ref-format.
                if (branch.isEmpty() || branch.startsWith('-') || branch.endsWith('.') ||
                    ".." in branch || branch.split('/').any { part ->
                        part.isEmpty() || part.startsWith('.') || part.endsWith(".lock") ||
                            part.any { it !in 'a'..'z' && it !in 'A'..'Z' &&
                                it !in '0'..'9' && it !in "._-" }
                    }) invalid()
                Head(Kind.BRANCH_REFERENCE,branch)
            } else {
                if (line.length !in listOf(40,64) ||
                    line.any { it !in '0'..'9' && it !in 'a'..'f' } ||
                    line.all { it == '0' }) invalid()
                Head(Kind.DETACHED_OBJECT_ID,line)
            }
            check()
            return result
        } finally { raw.fill(0) }
    }
}
