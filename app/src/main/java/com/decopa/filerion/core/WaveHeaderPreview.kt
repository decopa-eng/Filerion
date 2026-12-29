package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.Locale

/** Bounded RIFF/WAVE integer PCM header inspection, including exact extensible PCM. The first
 * data chunk is declared metadata, not observed audio or decoder capability. */
internal object WaveHeaderPreview {
    const val MAX_PREFIX = 64 * 1024
    private const val MAX_CHUNKS = 64
    // KSDATAFORMAT_SUBTYPE_PCM (00000001-0000-0010-8000-00AA00389B71), RIFF byte order.
    private val pcmGuid = byteArrayOf(1,0,0,0,0,0,16,0,0x80.toByte(),0,0,0xaa.toByte(),0,0x38,0x9b.toByte(),0x71)

    data class Header(val channels: Int, val sampleRate: Long, val bits: Int,
                      val blockAlign: Int, val dataBytes: Long, val declaredContainerBytes: Long,
                      val validBits: Int = bits, val channelMask: Long? = null) {
        val declaredFrames: Long get() = dataBytes / blockAlign
        val declaredDurationMillis: Long get() = declaredFrames * 1000L / sampleRate
    }

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        BinaryPreview.eligible(entry,listing) &&
            (entry.mimeType in setOf("audio/wav","audio/x-wav","audio/wave","audio/vnd.wave") ||
                entry.displayName.lowercase(Locale.ROOT).endsWith(".wav")) &&
            (entry.sizeBytes == null || entry.sizeBytes >= 44L)

    /** Consume only chunk headers and bounded pre-data metadata. Never read
     * samples, seek, play, allocate from untrusted lengths or infer integrity. */
    fun read(open: () -> InputStream, expectedBytes: Long?,
             cancelled: () -> Boolean = { false }): Header {
        fun invalid(): Nothing = throw IOException("Unsupported or incomplete PCM WAVE header")
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted)
                throw InterruptedIOException("WAVE inspection cancelled")
        }
        if (expectedBytes != null && expectedBytes < 44L) invalid()
        check()
        val scratch = ByteArray(4096)
        try {
            val result = open().use { input ->
                var position = 0L
                fun readExact(length: Int) {
                    if (length !in 1..scratch.size || position+length > MAX_PREFIX) invalid()
                    var count = 0
                    while (count < length) {
                        check()
                        val n = input.read(scratch,count,length-count)
                        check()
                        if (n <= 0 || n > length-count) invalid()
                        count += n
                    }
                    position += length
                }
                fun tag(at: Int, value: String): Boolean =
                    value.indices.all { scratch[at+it].toInt() and 255 == value[it].code }
                fun u16(at: Int): Int =
                    (scratch[at].toInt() and 255) or ((scratch[at+1].toInt() and 255) shl 8)
                fun u32(at: Int): Long =
                    u16(at).toLong() or (u16(at+2).toLong() shl 16)
                readExact(12)
                if (!tag(0,"RIFF") || !tag(8,"WAVE")) invalid()
                val end = u32(4)+8L
                if (end < 44L || end % 2L != 0L ||
                    (expectedBytes != null && expectedBytes != end)) invalid()
                var channels = 0
                var rate = 0L
                var bits = 0
                var align = 0
                var validBits = 0
                var channelMask: Long? = null
                var formatSeen = false
                var observed: Header? = null
                for (chunk in 0 until MAX_CHUNKS) {
                    check()
                    if (position+8 > end) invalid()
                    readExact(8)
                    val length = u32(4)
                    val padded = length+(length and 1L)
                    if (padded > end-position) invalid()
                    when {
                        tag(0,"fmt ") -> {
                            if (formatSeen || length !in setOf(16L,18L,40L)) invalid()
                            readExact(length.toInt())
                            val format = u16(0)
                            channels = u16(2)
                            rate = u32(4)
                            val byteRate = u32(8)
                            align = u16(12)
                            bits = u16(14)
                            if (channels !in 1..32 || rate !in 1L..768000L ||
                                bits !in setOf(8,16,24,32) || align != channels*(bits/8) ||
                                byteRate != rate*align) invalid()
                            when (format) {
                                1 -> {
                                    if (length != 16L && (length != 18L || u16(16) != 0)) invalid()
                                    validBits = bits
                                }
                                0xfffe -> {
                                    if (length != 40L || u16(16) != 22 ||
                                        pcmGuid.indices.any { scratch[24+it] != pcmGuid[it] }) invalid()
                                    validBits = u16(18)
                                    val mask = u32(20)
                                    // Only standard speaker-position bits are admitted. Zero
                                    // is unspecified; a nonzero mask must match channel count.
                                    if (validBits !in 1..bits || mask and 0xfffc0000L != 0L ||
                                        (mask != 0L && java.lang.Long.bitCount(mask) != channels)) invalid()
                                    channelMask = mask
                                }
                                else -> invalid()
                            }
                            formatSeen = true
                        }
                        tag(0,"data") -> {
                            if (!formatSeen || length % align != 0L) invalid()
                            observed = Header(channels,rate,bits,align,length,end,validBits,channelMask)
                            break
                        }
                        else -> {
                            if (padded > MAX_PREFIX-position) invalid()
                            var remaining = padded
                            while (remaining > 0) {
                                val n = minOf(remaining,scratch.size.toLong()).toInt()
                                readExact(n)
                                remaining -= n
                            }
                        }
                    }
                }
                observed ?: invalid()
            }
            check()
            return result
        } finally { scratch.fill(0) }
    }
}
