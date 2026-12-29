package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** One explicitly selected loose-object envelope, never repository traversal,
 * object graph validation, signature verification, config or command execution. */
internal object GitLooseObject {
    const val MAX_COMPRESSED = 1024 * 1024
    const val MAX_PAYLOAD = 4 * 1024 * 1024
    const val MAX_COMMIT_PREFIX = 4096
    const val MAX_PARENTS = 16
    const val MAX_TREE_BYTES = 16 * 1024
    const val MAX_TREE_ENTRIES = 32
    const val MAX_BLOB_TEXT_BYTES = 8192
    data class CommitLinks(val tree: String, val parents: List<String>)
    data class TreeEntry(val mode: String, val name: String, val objectId: String)
    data class Observation(val type: String, val bytes: Long, val objectId: String,
                           val commitLinks: CommitLinks? = null,
                           val treeEntries: List<TreeEntry>? = null,
                           val blobText: String? = null)

    /** Complete small-tree preview of canonical modes and portable UTF-8
     * names only. No path creation, symlink following or ID resolution.
     * A rejected preview does not invalidate a matching envelope digest. */
    private fun treeEntries(raw: ByteArray, width: Int): List<TreeEntry>? {
        val rows = ArrayList<TreeEntry>()
        val names = HashSet<String>()
        val hexDigits = "0123456789abcdef"
        var at = 0
        while (at < raw.size) {
            if (rows.size == MAX_TREE_ENTRIES) return null
            val modeAt = at
            while (at < raw.size && raw[at] != 32.toByte() && at-modeAt < 6) at++
            if (at == raw.size || raw[at] != 32.toByte()) return null
            val mode = String(raw,modeAt,at-modeAt,Charsets.US_ASCII)
            if (mode !in setOf("40000","100644","100755","120000","160000")) return null
            at++
            val nameAt = at
            while (at < raw.size && raw[at] != 0.toByte() &&
                at-nameAt <= DestinationNamePolicy.MAX_UTF8_BYTES) at++
            if (at == raw.size || raw[at] != 0.toByte() ||
                at-nameAt !in 1..DestinationNamePolicy.MAX_UTF8_BYTES) return null
            val name = try {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(raw,nameAt,at-nameAt)).toString()
            } catch (_: java.nio.charset.CharacterCodingException) { return null }
            if (DestinationNamePolicy.rejection(name) != null ||
                !names.add(DestinationNamePolicy.key(name))) return null
            at++
            if (raw.size-at < width) return null
            val id = StringBuilder(width*2)
            repeat(width) {
                val byte = raw[at++].toInt() and 255
                id.append(hexDigits[byte ushr 4]).append(hexDigits[byte and 15])
            }
            if (id.all { it == '0' }) return null
            rows.add(TreeEntry(mode,name,id.toString()))
        }
        return java.util.Collections.unmodifiableList(rows)
    }

    /** Only the leading tree and contiguous parent headers, followed by
     * an author header. Never decode/display personal data or resolve IDs. */
    private fun commitLinks(prefix: ByteArray, size: Int, width: Int): CommitLinks? {
        var at = 0
        fun starts(value: String): Boolean = at+value.length <= size &&
            value.indices.all { prefix[at+it].toInt() == value[it].code }
        fun identifier(label: String): String? {
            if (!starts(label)) return null
            at += label.length
            if (at+width >= size || prefix[at+width] != 10.toByte()) return null
            val value = String(prefix,at,width,Charsets.US_ASCII)
            if (!hex(value) || value.all { it == '0' }) return null
            at += width+1
            return value
        }
        val tree = identifier("tree ") ?: return null
        val parents = ArrayList<String>()
        while (starts("parent ")) {
            if (parents.size == MAX_PARENTS) return null
            val parent = identifier("parent ") ?: return null
            if (parent in parents) return null
            parents.add(parent)
        }
        if (!starts("author ") || at+7 >= size || prefix[at+7] == 10.toByte()) return null
        return CommitLinks(tree,java.util.Collections.unmodifiableList(parents))
    }
    private fun hex(value: String) = value.all { it in '0'..'9' || it in 'a'..'f' }

    /** Display-name shape is only a hint, not proof of a Git repository.
     * All actual reads still use the selected opaque row and scoped reader. */
    fun expectedId(entry: DirectoryEntry, listing: DirectoryResult.Entries, trail: FolderTrail): String? {
        val labels = trail.labels()
        if (labels.size < 3 || labels[labels.size-3] != ".git" ||
            labels[labels.size-2] != "objects") return null
        val prefix = labels.last()
        val name = entry.displayName
        if (prefix.length != 2 || !hex(prefix) || name.length !in listOf(38,62) ||
            !hex(name) || !BinaryPreview.eligible(entry,listing) ||
            (entry.sizeBytes != null && entry.sizeBytes !in 1L..MAX_COMPRESSED.toLong())) return null
        return (prefix+name).takeUnless { it.all { ch -> ch == '0' } }
    }

    fun read(expectedId: String, expectedBytes: Long?, open: () -> InputStream,
             cancelled: () -> Boolean = { false }): Observation {
        fun invalid(): Nothing = throw IOException("Invalid or unsupported loose Git object")
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        if (expectedId.length !in listOf(40,64) || !hex(expectedId) ||
            expectedId.all { it == '0' } ||
            (expectedBytes != null && expectedBytes !in 1L..MAX_COMPRESSED.toLong())) invalid()
        check()
        val compressed = ByteArray((expectedBytes?.toInt() ?: MAX_COMPRESSED)+1)
        val output = ByteArray(8192)
        val header = ByteArray(64)
        var previewBytes: ByteArray? = null
        var prefixSize = 0
        val inflater = Inflater()
        try {
            var count = 0
            open().use { input ->
                while (count < compressed.size) {
                    check()
                    val remaining = compressed.size-count
                    val n = input.read(compressed,count,remaining)
                    check()
                    if (n == -1) break
                    if (n <= 0 || n > remaining) invalid()
                    count += n
                }
            }
            check()
            if (count !in 1..MAX_COMPRESSED ||
                (expectedBytes != null && count.toLong() != expectedBytes)) invalid()
            inflater.setInput(compressed,0,count)
            val digest = MessageDigest.getInstance(if (expectedId.length == 40) "SHA-1" else "SHA-256")
            var headerSize = 0
            var type: String? = null
            var declared = -1L
            var payload = 0L
            while (!inflater.finished()) {
                check()
                val n = try { inflater.inflate(output) } catch (_: DataFormatException) { invalid() }
                check()
                if (n == 0) {
                    if (!inflater.finished()) invalid()
                    break
                }
                digest.update(output,0,n)
                var at = 0
                if (type == null) {
                    while (at < n && type == null) {
                        val value = output[at++]
                        if (value == 0.toByte()) {
                            val fields = String(header,0,headerSize,Charsets.US_ASCII).split(' ')
                            if (fields.size != 2 || fields[0] !in setOf("blob","tree","commit","tag") ||
                                fields[1].isEmpty() || fields[1].length > 7 ||
                                fields[1].any { it !in '0'..'9' } ||
                                (fields[1].length > 1 && fields[1][0] == '0')) invalid()
                            declared = fields[1].toLongOrNull() ?: invalid()
                            if (declared !in 0L..MAX_PAYLOAD.toLong()) invalid()
                            type = fields[0]
                            if (type == "commit") previewBytes = ByteArray(minOf(declared.toInt(),MAX_COMMIT_PREFIX))
                            else if ((type == "tree" && declared <= MAX_TREE_BYTES) ||
                                (type == "blob" && declared <= MAX_BLOB_TEXT_BYTES))
                                previewBytes = ByteArray(declared.toInt())
                        } else {
                            if (headerSize == header.size || value.toInt() !in 32..126) invalid()
                            header[headerSize++] = value
                        }
                    }
                }
                payload += n-at
                if (type != null && payload > declared) invalid()
                previewBytes?.let { prefix ->
                    val copied = minOf(n-at,prefix.size-prefixSize)
                    output.copyInto(prefix,prefixSize,at,at+copied)
                    prefixSize += copied
                }
            }
            check()
            if (inflater.remaining != 0 || type == null || payload != declared) invalid()
            val actual = digest.digest().joinToString("") { "%02x".format(java.util.Locale.ROOT,it.toInt() and 255) }
            if (actual != expectedId) invalid()
            check()
            val links = if (type == "commit")
                previewBytes?.let { commitLinks(it,prefixSize,expectedId.length) } else null
            val entries = if (type == "tree")
                previewBytes?.let { treeEntries(it,expectedId.length/2) } else null
            // Only complete, already digest-matched small blobs. Reuse the
            // literal decoder and its control-character and display policy.
            val text = if (type == "blob") previewBytes?.let { bytes ->
                try {
                    PlainTextPreview.readObserved({ java.io.ByteArrayInputStream(bytes) },
                        bytes.size.toLong(),cancelled).takeUnless { it.truncated }?.text
                } catch (_: IOException) {
                    check()
                    null
                }
            } else null
            check()
            return Observation(type,payload,actual,links,entries,text)
        } finally {
            inflater.end()
            compressed.fill(0)
            output.fill(0)
            header.fill(0)
            previewBytes?.fill(0)
        }
    }
}
