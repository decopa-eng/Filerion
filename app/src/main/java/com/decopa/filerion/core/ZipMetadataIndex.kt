package com.decopa.filerion.core

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.text.Normalizer
import java.util.Locale
import java.util.zip.ZipFile

/** Declared metadata only, not a verified payload or extraction plan. */
internal data class ZipMember(val name: String, val directory: Boolean, val bytes: Long,
                              val compressedBytes: Long, val crc32: Long, val method: Int)

/** Restricted classic ZIP index for an owner-controlled private, immutable stage.
 * Preflight bounds central metadata before opening the platform ZipFile parser.
 * Never opens member streams, extracts, creates paths or authorizes publication.
 */
internal object ZipMetadataIndex {
    const val MAX_ARCHIVE = 32L * 1024 * 1024
    const val MAX_CENTRAL = 1024L * 1024
    const val MAX_ENTRIES = 512
    private const val MAX_NAME = 4096
    private const val MAX_DEPTH = 32

    private fun reject(reason: String): Nothing = throw IOException(reason)
    private fun check(cancelled: () -> Boolean) {
        if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
    }
    private fun ByteArray.u16(i: Int): Int =
        (this[i].toInt() and 255) or ((this[i+1].toInt() and 255) shl 8)
    private fun ByteArray.u32(i: Int): Long = u16(i).toLong() or (u16(i+2).toLong() shl 16)
    private fun FileChannel.readAt(pos: Long, size: Int, cancelled: () -> Boolean): ByteArray {
        val buffer = ByteBuffer.allocate(size)
        var offset = pos
        while (buffer.hasRemaining()) {
            check(cancelled)
            val n = read(buffer, offset)
            if (n <= 0) reject("Short ZIP read")
            offset += n
        }
        return buffer.array()
    }

    private fun decode(raw: ByteArray, utf8: Boolean): String {
        if (!utf8 && raw.any { it.toInt() < 0 }) reject("Legacy filename encoding unsupported")
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString()
        } catch (_: CharacterCodingException) { reject("Invalid ZIP filename encoding") }
    }

    private fun extras(raw: ByteArray) {
        var pos = 0
        while (pos < raw.size) {
            if (raw.size-pos < 4) reject("Malformed ZIP extra")
            val tag = raw.u16(pos)
            val length = raw.u16(pos+2)
            pos += 4
            if (length > raw.size-pos) reject("Malformed ZIP extra")
            // These can change the interpreted name, sizes or encryption semantics.
            if (tag == 0x0001 || tag == 0x7075 || tag == 0x9901 || tag == 0x0017) reject("Unsupported ZIP extra")
            pos += length
        }
    }

    private class PathNode(val spelling: String, val directory: Boolean, var explicit: Boolean) {
        val children = HashMap<String, PathNode>()
    }

    private fun admitName(name: String, root: PathNode) {
        val directory = name.endsWith('/')
        val parts = name.removeSuffix("/").split('/')
        if (parts.size > MAX_DEPTH || parts.any { DestinationNamePolicy.rejection(it) != null })
            reject("Nonportable ZIP path")
        var parent = root
        for ((i, part) in parts.withIndex()) {
            val normalized = Normalizer.normalize(
                Normalizer.normalize(part, Normalizer.Form.NFKC).uppercase(Locale.ROOT), Normalizer.Form.NFKC)
            val last = i == parts.lastIndex
            val folder = !last || directory
            val prior = parent.children[normalized]
            if (prior != null) {
                if (prior.spelling != part || !prior.directory || !folder || (last && prior.explicit))
                    reject("ZIP name collision")
                if (last) prior.explicit = true
                parent = prior
            } else {
                val node = PathNode(part, folder, last)
                parent.children[normalized] = node
                parent = node
            }
        }
    }

    private fun envelope(path: Path, cancelled: () -> Boolean): List<ZipMember> =
        FileChannel.open(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS).use { file ->
            val size = file.size()
            if (size !in 22..MAX_ARCHIVE) reject("ZIP input bound")
            val tailSize = minOf(size, 65557).toInt()
            val tail = file.readAt(size-tailSize, tailSize, cancelled)
            var found = -1
            for (i in tail.size-22 downTo 0) {
                if (tail.u32(i) == 0x06054b50L && i+22+tail.u16(i+20) == tail.size) {
                    if (found >= 0) reject("Ambiguous ZIP end")
                    found = i
                }
            }
            check(cancelled)
            if (found < 0) reject("Missing ZIP end")
            val count = tail.u16(found+10)
            if (tail.u16(found+4) != 0 || tail.u16(found+6) != 0 || tail.u16(found+8) != count)
                reject("Multivolume ZIP unsupported")
            val bytes = tail.u32(found+12)
            val offset = tail.u32(found+16)
            val end = size-tailSize+found
            if (count > MAX_ENTRIES || bytes > MAX_CENTRAL || offset > end || bytes != end-offset)
                reject("ZIP central bound")
            if (count == 0 && offset != 0L) reject("Noncanonical empty ZIP")
            val members = ArrayList<ZipMember>(count)
            val paths = PathNode("", true, false)
            val localOffsets = HashSet<Long>()
            var cursor = offset
            repeat(count) {
                check(cancelled)
                if (end-cursor < 46) reject("Short ZIP central record")
                val head = file.readAt(cursor, 46, cancelled)
                if (head.u32(0) != 0x02014b50L) reject("Invalid ZIP central signature")
                val flags = head.u16(8)
                val method = head.u16(10)
                if (method != 0 && method != 8) reject("Unsupported ZIP method")
                val allowed = if (method == 8) 0x080e else 0x0808
                if (flags and allowed.inv() != 0) reject("Unsupported ZIP flags")
                if (head.u16(34) != 0) reject("Multivolume ZIP entry")
                val compressed = head.u32(20)
                val expanded = head.u32(24)
                val local = head.u32(42)
                if (compressed == 0xffffffffL || expanded == 0xffffffffL ||
                    local > offset || offset-local < 30 || compressed > offset-local-30 ||
                    !localOffsets.add(local)) reject("Invalid classic ZIP extent")
                if (method == 0 && compressed != expanded) reject("Stored ZIP size mismatch")
                val nameLength = head.u16(28)
                val extraLength = head.u16(30)
                val record = 46L+nameLength+extraLength+head.u16(32)
                if (nameLength !in 1..MAX_NAME || record > end-cursor) reject("ZIP record bound")
                val name = decode(file.readAt(cursor+46, nameLength, cancelled), flags and 0x0800 != 0)
                extras(file.readAt(cursor+46+nameLength, extraLength, cancelled))
                val directory = name.endsWith('/')
                // Reject known Unix special entries and DOS volume labels. Metadata may still lie.
                val attrs = head.u32(38)
                val type = (attrs ushr 16).toInt() and 0xf000
                if (type != 0 && type != (if (directory) 0x4000 else 0x8000))
                    reject("Unsupported ZIP entry type")
                if (attrs and 8L != 0L || (attrs and 16L != 0L && !directory) ||
                    (directory && expanded != 0L)) reject("Invalid ZIP directory attributes")
                admitName(name, paths)
                members.add(ZipMember(name, directory, expanded, compressed, head.u32(16), method))
                cursor += record
            }
            if (cursor != end || file.size() != size) reject("ZIP central extent changed")
            check(cancelled)
            members
        }

    fun readPrivate(path: Path, cancelled: () -> Boolean = { false }): List<ZipMember> {
        val expected = envelope(path, cancelled)
        check(cancelled)
        // Cross-check a platform parser; do not consume any uncompressed content.
        ZipFile(path.toFile(), Charsets.UTF_8).use { zip ->
            if (zip.size() != expected.size) reject("ZIP parser count mismatch")
            val byName = expected.associateBy { it.name }.toMutableMap()
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                check(cancelled)
                val item = entries.nextElement()
                val metadata = byName.remove(item.name) ?: reject("ZIP parser identity mismatch")
                if (metadata != ZipMember(item.name, item.isDirectory, item.size,
                        item.compressedSize, item.crc, item.method)) reject("ZIP parser metadata mismatch")
            }
            if (byName.isNotEmpty()) reject("Missing ZIP members")
        }
        check(cancelled)
        return expected.toList()
    }
}
