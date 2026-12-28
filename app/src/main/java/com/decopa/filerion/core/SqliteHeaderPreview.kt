package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import java.util.Locale

/** Observed SQLite 3 main-file header only, not database integrity,
 * transaction consistency, actual file length, or permission to open SQL. */
internal data class SqliteHeader(val pageBytes: Int, val reservedBytes: Int,
    val writeVersion: Int, val readVersion: Int, val headerPages: Long?,
    val schemaFormat: Int, val encoding: Int, val userVersion: Long,
    val applicationId: Long, val writerVersion: Long)

internal object SqliteHeaderPreview {
    private const val HEADER = 100
    private val magic = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean {
        if (!BinaryPreview.eligible(entry,listing)) return false
        val name = entry.displayName.lowercase(Locale.ROOT)
        return entry.mimeType == "application/vnd.sqlite3" ||
            entry.mimeType == "application/x-sqlite3" ||
            name.endsWith(".sqlite") || name.endsWith(".sqlite3") || name.endsWith(".db")
    }

    fun read(open: () -> InputStream, cancelled: () -> Boolean = { false }): SqliteHeader =
        readObserved(open,null,cancelled)

    /** Only the fixed header is consumed; a known smaller file cannot contain it. */
    fun readObserved(open: () -> InputStream, expectedBytes: Long?,
                     cancelled: () -> Boolean = { false }): SqliteHeader {
        if (expectedBytes != null && expectedBytes < HEADER) throw IOException("SQLite header exceeds observed length")
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted)
                throw InterruptedIOException("SQLite header inspection cancelled")
        }
        fun invalid(): Nothing = throw IOException("Unsupported SQLite header")
        check()
        val raw = ByteArray(HEADER)
        try {
            var count = 0
            open().use { input ->
                while (count < HEADER) {
                    check()
                    val remaining = HEADER-count
                    val n = input.read(raw,count,remaining)
                    check()
                    if (n <= 0 || n > remaining) invalid()
                    count += n
                }
            }
            check()
            if (magic.indices.any { raw[it] != magic[it] }) invalid()
            val buffer = ByteBuffer.wrap(raw)
            fun u8(offset: Int) = raw[offset].toInt() and 255
            fun u32(offset: Int) = buffer.getInt(offset).toLong() and 0xffffffffL
            val encoded = buffer.getShort(16).toInt() and 65535
            val page = if (encoded == 1) 65536 else encoded
            val reserved = u8(20)
            val write = u8(18)
            val read = u8(19)
            if (page !in 512..65536 || (page and (page-1)) != 0 ||
                page-reserved < 480 || write !in 1..2 || read !in 1..2 ||
                u8(21) != 64 || u8(22) != 32 || u8(23) != 32 ||
                (72 until 92).any { raw[it] != 0.toByte() }) invalid()
            val schema = u32(44)
            val encoding = u32(56)
            // Zero can occur in an empty/uninitialized schema. Retain as unknown,
            // never infer that the database contains no tables.
            if (schema > 4 || encoding > 3) invalid()
            val pages = u32(28).takeIf { it != 0L && u32(24) == u32(92) }
            check()
            return SqliteHeader(page,reserved,write,read,pages,schema.toInt(),
                encoding.toInt(),u32(60),u32(68),u32(96))
        } finally { raw.fill(0) }
    }
}
