package com.decopa.filerion.core

import java.io.IOException
import java.io.OutputStream

/** Explicit lossy pixel-copy scrub. Only the freshly encoded single-scan
 * baseline JPEG enters this filter; source JPEG bytes are never copied here.
 * Remove all APPn and COM segments. Refuse unknown markers and trailing data. */
internal object JpegScrub {
    const val MAX_ENCODED = 4 * 1024 * 1024
    fun outputName(name: String): String? {
        val extension = name.substringAfterLast('.', "")
        if (!extension.equals("jpg",true) && !extension.equals("jpeg",true)) return null
        val stem = name.dropLast(extension.length+1)
        if (stem.isEmpty()) return null
        val result = stem+"_clean.jpg"
        return result.takeIf { DestinationNamePolicy.rejection(it) == null &&
            DestinationNamePolicy.key(it) != DestinationNamePolicy.key(name) }
    }
    fun eligible(entry: DirectoryEntry,listing: DirectoryResult.Entries): Boolean =
        entry.mimeType == "image/jpeg" && !entry.isDirectory && ImagePreviewPolicy.eligible(entry,listing) &&
            outputName(entry.displayName) != null

    /** Fixed allocation, no unbounded ByteArrayOutputStream growth; wipe on close. */
    class EncodingBuffer : OutputStream() {
        private val bytes = ByteArray(MAX_ENCODED)
        private var count = 0
        private var closed = false
        override fun write(b: Int) {
            if (closed || count >= bytes.size) throw IOException("JPEG output bound")
            bytes[count++] = b.toByte()
        }
        override fun write(b: ByteArray,off: Int,len: Int) {
            if (off < 0 || len < 0 || off > b.size-len) throw IndexOutOfBoundsException()
            if (closed || len > bytes.size-count) throw IOException("JPEG output bound")
            b.copyInto(bytes,count,off,off+len)
            count += len
        }
        fun finish(cancelled: () -> Boolean): ByteArray {
            if (closed) throw IOException("JPEG output closed")
            val encoded = bytes.copyOf(count)
            try { return strip(encoded,cancelled) } finally { encoded.fill(0) }
        }
        override fun close() { closed = true; bytes.fill(0); count = 0 }
    }

    fun strip(encoded: ByteArray,cancelled: () -> Boolean = { false }): ByteArray {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        check()
        if (encoded.size !in 4..MAX_ENCODED) throw IOException("JPEG size bound")
        fun u(i: Int) = encoded[i].toInt() and 255
        if (u(0) != 255 || u(1) != 216) throw IOException("Missing JPEG SOI")
        val output = ByteArray(encoded.size)
        var written = 2
        output[0] = 255.toByte()
        output[1] = 216.toByte()
        var pos = 2
        var frame = false
        var quant = false
        var huffman = false
        var segments = 0
        try {
            while (pos < encoded.size) {
                check()
                if (++segments > 256 || u(pos++) != 255) throw IOException("Invalid JPEG marker")
                while (pos < encoded.size && u(pos) == 255) pos++
                if (pos >= encoded.size) throw IOException("Truncated JPEG marker")
                val marker = u(pos++)
                if (marker !in 0xe0..0xef && marker !in setOf(0xfe,0xc0,0xc4,0xdb,0xdd,0xda))
                    throw IOException("Unsupported JPEG marker")
                if (encoded.size-pos < 2) throw IOException("Truncated JPEG segment")
                val length = (u(pos) shl 8) or u(pos+1)
                if (length < 2 || length > encoded.size-pos) throw IOException("Invalid JPEG segment length")
                val end = pos+length
                if (marker == 0xc0) {
                    if (frame || length < 11 || u(pos+2) != 8) throw IOException("Unsupported JPEG frame")
                    val height = (u(pos+3) shl 8) or u(pos+4)
                    val width = (u(pos+5) shl 8) or u(pos+6)
                    val components = u(pos+7)
                    if (width !in 1..ImagePreviewPolicy.MAX_OUTPUT_EDGE ||
                        height !in 1..ImagePreviewPolicy.MAX_OUTPUT_EDGE ||
                        components !in setOf(1,3) || length != 8+3*components)
                        throw IOException("JPEG frame outside bound")
                    frame = true
                }
                if (marker == 0xdb) quant = true
                if (marker == 0xc4) huffman = true
                if (marker == 0xdd && length != 4) throw IOException("Invalid JPEG restart interval")
                if (marker !in 0xe0..0xef && marker != 0xfe) {
                    output[written++] = 255.toByte()
                    output[written++] = marker.toByte()
                    encoded.copyInto(output,written,pos,end)
                    written += length
                }
                pos = end
                if (marker != 0xda) continue
                if (!frame || !quant || !huffman || length < 8) throw IOException("Incomplete JPEG scan header")
                val start = pos
                var data = false
                while (pos < encoded.size) {
                    if ((pos and 4095) == 0) check()
                    if (u(pos++) != 255) { data = true; continue }
                    var fill = 0
                    while (pos < encoded.size && u(pos) == 255) {
                        pos++
                        if (++fill > 16) throw IOException("JPEG marker fill bound")
                    }
                    if (pos >= encoded.size) throw IOException("Truncated JPEG scan")
                    when (u(pos++)) {
                        0 -> { if (fill != 0) throw IOException("Invalid JPEG byte stuffing"); data = true }
                        in 0xd0..0xd7 -> Unit
                        0xd9 -> {
                            if (!data || pos != encoded.size) throw IOException("Empty JPEG scan or trailing bytes")
                            check()
                            encoded.copyInto(output,written,start,pos)
                            written += pos-start
                            return output.copyOf(written)
                        }
                        else -> throw IOException("Unexpected marker inside JPEG scan")
                    }
                }
                throw IOException("Missing JPEG EOI")
            }
            throw IOException("Missing JPEG scan")
        } finally { output.fill(0) }
    }
}
