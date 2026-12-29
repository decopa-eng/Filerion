package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream

/** Explicit packed-refs inspection; never resolves IDs, loads config,
 * contacts a remote, or establishes the current branch or working tree. */
internal object GitPackedRefsPreview {
    const val MAX_BYTES = 16 * 1024
    const val MAX_REFS = 64
    private const val MAX_NAME = 240
    data class Ref(val name: String, val objectId: String, val peeledId: String? = null)
    data class Observation(val refs: List<Ref>, val idWidth: Int?)

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries, trail: FolderTrail): Boolean =
        trail.currentName == ".git" && entry.displayName == "packed-refs" &&
            BinaryPreview.eligible(entry,listing) &&
            (entry.sizeBytes == null || entry.sizeBytes in 0L..MAX_BYTES.toLong())

    internal fun validName(name: String): Boolean =
        name.length in 6..MAX_NAME && name.startsWith("refs/") &&
            !name.endsWith('.') && ".." !in name &&
            name.split('/').all { part ->
                part.isNotEmpty() && !part.startsWith('.') && !part.endsWith(".lock") &&
                    part.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "._-" }
            } && name.count { it == '/' } >= 2

    private fun validId(id: String): Boolean =
        id.length in listOf(40,64) && id.any { it != '0' } &&
            id.all { it in '0'..'9' || it in 'a'..'f' }

    fun read(open: () -> InputStream, expectedBytes: Long?,
             cancelled: () -> Boolean = { false }): Observation {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        fun invalid(): Nothing = throw IOException("Unsupported packed refs")
        if (expectedBytes != null && expectedBytes !in 0L..MAX_BYTES.toLong()) invalid()
        check()
        val raw = ByteArray((expectedBytes?.toInt() ?: MAX_BYTES)+1)
        try {
            var count = 0
            open().use { stream ->
                while (count < raw.size) {
                    check()
                    val remaining = raw.size-count
                    val n = stream.read(raw,count,remaining)
                    check()
                    if (n == -1) break
                    if (n <= 0 || n > remaining) invalid()
                    count += n
                }
            }
            check()
            if (count > MAX_BYTES || (expectedBytes != null && count.toLong() != expectedBytes)) invalid()
            if ((0 until count).any { raw[it] != 10.toByte() && raw[it].toInt() !in 32..126 }) invalid()
            val rows = ArrayList<Ref>()
            val names = HashSet<String>()
            var width: Int? = null
            var declaredSorted = false
            var at = 0
            var lineNumber = 0
            while (at < count) {
                check()
                val start = at
                while (at < count && raw[at] != 10.toByte()) at++
                val line = String(raw,start,at-start,Charsets.US_ASCII)
                if (at < count) at++
                lineNumber++
                if (lineNumber == 1 && line.startsWith("# pack-refs with:")) {
                    val traits = line.removePrefix("# pack-refs with:").trim().split(' ').filter { it.isNotEmpty() }
                    if (traits.any { it !in listOf("peeled","fully-peeled","sorted") } ||
                        traits.toSet().size != traits.size) invalid()
                    declaredSorted = "sorted" in traits
                    continue
                }
                if (line.startsWith('^')) {
                    val id = line.substring(1)
                    val last = rows.lastOrNull() ?: invalid()
                    if (!validId(id) || id.length != width || last.peeledId != null) invalid()
                    rows[rows.lastIndex] = last.copy(peeledId=id)
                    continue
                }
                val separator = line.indexOf(' ')
                if (separator !in listOf(40,64) || rows.size == MAX_REFS) invalid()
                val id = line.substring(0,separator)
                val name = line.substring(separator+1)
                if (!validId(id) || !validName(name) || !names.add(name) ||
                    (width != null && width != id.length)) invalid()
                // ASCII names make String ordering identical to Git's byte order.
                if (declaredSorted && rows.lastOrNull()?.let { it.name >= name } == true) invalid()
                width = id.length
                rows.add(Ref(name,id))
            }
            check()
            return Observation(java.util.Collections.unmodifiableList(rows),width)
        } finally { raw.fill(0) }
    }
}
