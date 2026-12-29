package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.Locale

/** Native FLAC STREAMINFO declaration only (RFC 9639 section 8.2).
 * No frame reads, decoder, metadata traversal or integrity claim. */
internal object FlacStreamInfoPreview {
    const val PREFIX_BYTES = 42

    data class Header(val sampleRate: Int, val channels: Int, val bits: Int,
                      val declaredSamples: Long?, val minBlock: Int, val maxBlock: Int,
                      val minFrame: Int?, val maxFrame: Int?, val lastMetadata: Boolean) {
        val declaredDurationMillis: Long? get() = declaredSamples?.let { it*1000L/sampleRate }
    }

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        BinaryPreview.eligible(entry,listing) &&
            (entry.mimeType == "audio/flac" || entry.mimeType == "audio/x-flac" ||
                entry.displayName.lowercase(Locale.ROOT).endsWith(".flac")) &&
            (entry.sizeBytes == null || entry.sizeBytes >= PREFIX_BYTES)

    /** The fixed prefix is read once; unknown sample/frame counts stay unknown.
     * Known size must admit the header, minimum remaining metadata overhead,
     * and each declared frame bound. This is an upper bound, not a frame read. */
    fun read(open: () -> InputStream, expectedBytes: Long?,
             cancelled: () -> Boolean = { false }): Header {
        fun invalid(): Nothing = throw IOException("Unsupported or incomplete native FLAC STREAMINFO")
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted)
                throw InterruptedIOException("FLAC inspection cancelled")
        }
        if (expectedBytes != null && expectedBytes < PREFIX_BYTES) invalid()
        check()
        val raw = ByteArray(PREFIX_BYTES)
        try {
            open().use { input ->
                var count = 0
                while (count < raw.size) {
                    check()
                    val n = input.read(raw,count,raw.size-count)
                    check()
                    if (n <= 0 || n > raw.size-count) invalid()
                    count += n
                }
            }
            check()
            fun u8(at: Int) = raw[at].toInt() and 255
            fun u16(at: Int) = (u8(at) shl 8) or u8(at+1)
            fun u24(at: Int) = (u16(at) shl 8) or u8(at+2)
            if (u8(0)!=102 || u8(1)!=76 || u8(2)!=97 || u8(3)!=67 ||
                (u8(4) and 127)!=0 || u24(5)!=34) invalid()
            val last = (u8(4) and 128)!=0
            val minBlock = u16(8)
            val maxBlock = u16(10)
            val minFrame = u24(12).takeUnless { it==0 }
            val maxFrame = u24(15).takeUnless { it==0 }
            val rate = (u16(18) shl 4) or (u8(20) ushr 4)
            val channels = ((u8(20) ushr 1) and 7)+1
            val bits = (((u8(20) and 1) shl 4) or (u8(21) ushr 4))+1
            val samples = (((u8(21) and 15).toLong() shl 32) or
                (u16(22).toLong() shl 16) or u16(24).toLong()).takeUnless { it==0L }
            if (minBlock < 16 || maxBlock < minBlock ||
                (minFrame != null && maxFrame != null && minFrame > maxFrame) ||
                rate==0 || bits !in 4..32) invalid()
            if (expectedBytes != null) {
                // Any later metadata consumes at least a four-byte block header.
                // Actual later metadata may consume more; never infer frame integrity.
                val available = expectedBytes - PREFIX_BYTES - (if (last) 0L else 4L)
                if (available < 0L || (samples != null && available == 0L) ||
                    (minFrame != null && minFrame.toLong() > available) ||
                    (maxFrame != null && maxFrame.toLong() > available)) invalid()
            }
            check()
            return Header(rate,channels,bits,samples,minBlock,maxBlock,minFrame,maxFrame,last)
        } finally { raw.fill(0) }
    }
}
