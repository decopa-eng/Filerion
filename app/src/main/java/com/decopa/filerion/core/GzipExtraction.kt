package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** Single RFC 1952 DEFLATE member; validate complete trailer and EOF before
 * returning EOF to the journaled stager. Never use embedded filenames. */
internal object GzipExtraction {
    const val MAX_COMPRESSED = 16L * 1024 * 1024
    const val MAX_EXPANDED = 32L * 1024 * 1024
    private const val CHUNK = 32 * 1024
    private const val MAX_HEADER = 64 * 1024
    private val types = setOf("application/gzip","application/x-gzip","application/octet-stream")

    fun outputName(name: String): String? {
        if (!name.endsWith(".gz",ignoreCase=true)) return null
        val candidate = name.dropLast(3)
        return candidate.takeIf { DestinationNamePolicy.rejection(it) == null &&
            DestinationNamePolicy.key(it) != DestinationNamePolicy.key(name) }
    }
    fun eligible(entry: DirectoryEntry,listing: DirectoryResult.Entries): Boolean =
        entry.mimeType in types && DirectoryListing.containsUniqueRow(entry,listing) &&
            !entry.isDirectory && outputName(entry.displayName) != null &&
            (entry.sizeBytes == null || entry.sizeBytes in 20L..MAX_COMPRESSED)

    fun open(source: InputStream,expected: Long?,cancelled: () -> Boolean): InputStream {
        var decoded: Member? = null
        try {
            if (expected != null && expected !in 20L..MAX_COMPRESSED)
                throw IOException("GZIP source outside bound")
            decoded = Member(source,expected,cancelled)
            decoded.header()
            return decoded
        } catch (t: Throwable) {
            try { if (decoded == null) source.close() else decoded.close() }
            catch (close: Throwable) { t.addSuppressed(close) }
            throw t
        }
    }

    private class Member(source: InputStream,private val expected: Long?,
                         private val cancelled: () -> Boolean) : InputStream() {
        private var compressed = 0L
        private var expanded = 0L
        private val bounded = object : InputStream() {
            override fun read(): Int {
                check()
                val value = source.read()
                check()
                if (value != -1) account(1)
                return value
            }
            override fun read(b: ByteArray,off: Int,len: Int): Int {
                check()
                if (len == 0) return 0
                val n = minOf(len.toLong(),(expected ?: MAX_COMPRESSED)-compressed+1).toInt()
                if (n <= 0) throw IOException("GZIP compressed bound")
                val read = source.read(b,off,n)
                check()
                if (read == -1) return -1
                if (read !in 1..n) throw IOException("Invalid compressed stream progress")
                account(read)
                return read
            }
            override fun close() = source.close()
        }
        private val input = PushbackInputStream(bounded,CHUNK)
        private val inflater = Inflater(true)
        private val buffer = ByteArray(CHUNK)
        private val single = ByteArray(1)
        private val crc = CRC32()
        private var lastInput = 0
        private var finished = false
        private var closed = false

        private fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        private fun account(n: Int) {
            compressed += n
            if (compressed > (expected ?: MAX_COMPRESSED)) throw IOException("GZIP compressed bound")
        }
        private fun required(): Int = input.read().takeIf { it >= 0 }
            ?: throw IOException("Truncated GZIP")
        fun header() {
            val headerCrc = CRC32()
            var count = 0
            fun byte(): Int {
                check()
                if (++count > MAX_HEADER) throw IOException("GZIP header bound")
                return required().also { headerCrc.update(it) }
            }
            if (byte() != 0x1f || byte() != 0x8b || byte() != 8) throw IOException("Invalid GZIP signature/method")
            val flags = byte()
            if (flags and 0xe0 != 0) throw IOException("Reserved GZIP flags")
            repeat(6) { byte() }
            if (flags and 4 != 0) {
                val length = byte() or (byte() shl 8)
                repeat(length) { byte() }
            }
            if (flags and 8 != 0) while (byte() != 0) { /* ignore embedded name */ }
            if (flags and 16 != 0) while (byte() != 0) { /* ignore comment */ }
            if (flags and 2 != 0) {
                val supplied = required() or (required() shl 8)
                if (supplied != (headerCrc.value and 0xffff).toInt()) throw IOException("GZIP header CRC mismatch")
            }
        }
        private fun trailer() {
            val remaining = inflater.remaining
            if (remaining > 0) input.unread(buffer,lastInput-remaining,remaining)
            fun u32(): Long {
                var result = 0L
                for (i in 0..3) result = result or (required().toLong() shl (8*i))
                return result
            }
            if (u32() != crc.value || u32() != expanded) throw IOException("GZIP CRC or size mismatch")
            // Refuse concatenated members and trailing bytes rather than silently ignore data.
            if (input.read() != -1 || (expected != null && expected != compressed))
                throw IOException("Unexpected GZIP trailing bytes or length")
            check()
            finished = true
        }
        override fun read(): Int {
            val n = read(single,0,1)
            return if (n == -1) -1 else single[0].toInt() and 255
        }
        override fun read(b: ByteArray,off: Int,len: Int): Int {
            if (off < 0 || len < 0 || off > b.size-len) throw IndexOutOfBoundsException()
            if (closed) throw IOException("GZIP stream closed")
            if (len == 0) return 0
            check()
            if (finished) return -1
            while (true) {
                check()
                if (inflater.finished()) { trailer(); return -1 }
                if (inflater.needsDictionary()) throw IOException("GZIP dictionary unsupported")
                if (inflater.needsInput()) {
                    lastInput = input.read(buffer)
                    if (lastInput <= 0) throw IOException("Truncated GZIP DEFLATE")
                    inflater.setInput(buffer,0,lastInput)
                }
                val limit = minOf(len.toLong(),CHUNK.toLong(),MAX_EXPANDED-expanded+1).toInt()
                val n = try { inflater.inflate(b,off,limit) }
                    catch (e: DataFormatException) { throw IOException("Invalid GZIP DEFLATE",e) }
                check()
                if (n > 0) {
                    expanded += n
                    if (expanded > MAX_EXPANDED) throw IOException("GZIP expanded bound")
                    crc.update(b,off,n)
                    return n
                }
                if (!inflater.finished() && !inflater.needsInput())
                    throw IOException("Invalid GZIP inflater progress")
            }
        }
        override fun close() {
            if (closed) return
            closed = true
            try { inflater.end() } finally {
                buffer.fill(0)
                single.fill(0)
                input.close()
            }
        }
    }
}
