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
    data class Observation(val type: String, val bytes: Long, val objectId: String)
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
                        } else {
                            if (headerSize == header.size || value.toInt() !in 32..126) invalid()
                            header[headerSize++] = value
                        }
                    }
                }
                payload += n-at
                if (type != null && payload > declared) invalid()
            }
            check()
            if (inflater.remaining != 0 || type == null || payload != declared) invalid()
            val actual = digest.digest().joinToString("") { "%02x".format(java.util.Locale.ROOT,it.toInt() and 255) }
            if (actual != expectedId) invalid()
            check()
            return Observation(type,payload,actual)
        } finally {
            inflater.end()
            compressed.fill(0)
            output.fill(0)
            header.fill(0)
        }
    }
}
