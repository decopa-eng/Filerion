package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Bounded flat ZIP of explicitly selected file observations. No filesystem
 * paths, directory traversal, source mutation or persistent archive workspace. */
internal object ZipCreation {
    const val MAX_FILES = 32
    const val MAX_SOURCE_BYTES = 8L * 1024 * 1024
    const val MAX_ARCHIVE_BYTES = 9L * 1024 * 1024

    fun admitted(entries: List<DirectoryEntry>, snapshot: DirectoryResult.Entries): Boolean {
        if (entries.size !in 1..MAX_FILES) return false
        val ids = HashSet<String>()
        val names = HashSet<String>()
        var total = 0L
        for (entry in entries) {
            val size = entry.sizeBytes ?: return false
            if (!ExportPolicy.eligible(entry,snapshot) || !ids.add(entry.documentId) ||
                !names.add(DestinationNamePolicy.key(entry.displayName)) ||
                size > MAX_SOURCE_BYTES-total) return false
            total += size
        }
        return true
    }

    private class Buffer : ByteArrayOutputStream() {
        private fun admit(n: Int) {
            if (n < 0 || n.toLong() > MAX_ARCHIVE_BYTES-count)
                throw IOException("ZIP output exceeds bound")
        }
        override fun write(b: Int) { admit(1); super.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) {
            admit(len)
            super.write(b,off,len)
        }
        // The consumer is synchronous and may open only during this callback.
        fun open(): InputStream = ByteArrayInputStream(buf,0,count)
        fun wipe() { buf.fill(0); reset() }
    }

    fun <T> create(entries: List<DirectoryEntry>, snapshot: DirectoryResult.Entries,
                   cancelled: () -> Boolean,
                   withSource: (DirectoryEntry, (() -> InputStream, () -> Boolean, Long?) -> Unit) -> Unit,
                   consume: (() -> InputStream, Long) -> T): T {
        if (!admitted(entries,snapshot)) throw IOException("ZIP selection outside bound")
        fun check(stopped: () -> Boolean = { false }) {
            if (cancelled() || stopped() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        val archive = Buffer()
        val buffer = ByteArray(64*1024)
        try {
            check()
            ZipOutputStream(archive,Charsets.UTF_8).use { zip ->
                for (entry in entries) {
                    check()
                    val size = requireNotNull(entry.sizeBytes)
                    var used = false
                    zip.putNextEntry(ZipEntry(entry.displayName))
                    withSource(entry) { open,stopped,observed ->
                        if (used || observed != size) throw IOException("ZIP source metadata changed")
                        used = true
                        check(stopped)
                        var remaining = size
                        open().use { input ->
                            while (remaining > 0) {
                                check(stopped)
                                val requested = minOf(buffer.size.toLong(),remaining).toInt()
                                val n = input.read(buffer,0,requested)
                                check(stopped)
                                if (n !in 1..requested) throw IOException("ZIP source size changed")
                                zip.write(buffer,0,n)
                                remaining -= n
                            }
                            check(stopped)
                            if (input.read() != -1) throw IOException("ZIP source grew")
                        }
                        check(stopped)
                    }
                    if (!used) throw IOException("Missing ZIP source")
                    check()
                    zip.closeEntry()
                }
                check()
            }
            check()
            val length = archive.size().toLong()
            if (length !in 22L..MAX_ARCHIVE_BYTES) throw IOException("Invalid ZIP output")
            val result = consume(archive::open,length)
            check()
            return result
        } finally {
            buffer.fill(0)
            archive.wipe()
        }
    }
}
