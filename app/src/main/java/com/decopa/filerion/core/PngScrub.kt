package com.decopa.filerion.core

import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** Restricted static, noninterlaced 8-bit PNG. Keep original scan bytes and
 * essential palette/transparency; remove ancillary metadata without reencoding.
 * Validate every chunk CRC and the exact single zlib stream including row bounds. */
internal object PngScrub {
    const val MAX_BYTES = ImagePreviewPolicy.MAX_BYTES
    const val MAX_EDGE = 2048
    const val MAX_PIXELS = 2048L * 2048
    private val signature = byteArrayOf(0x89.toByte(),80,78,71,13,10,26,10)
    data class Clean(val bytes: ByteArray,val width: Int,val height: Int)

    fun outputName(name: String): String? {
        if (!name.endsWith(".png",true) || name.length <= 4) return null
        val result = name.dropLast(4)+"_clean.png"
        return result.takeIf { DestinationNamePolicy.rejection(it) == null }
    }
    fun eligible(entry: DirectoryEntry,listing: DirectoryResult.Entries): Boolean =
        entry.mimeType == "image/png" && !entry.isDirectory && ImagePreviewPolicy.eligible(entry,listing) &&
            outputName(entry.displayName) != null

    fun strip(input: ByteArray,cancelled: () -> Boolean = { false }): Clean {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        check()
        if (input.size !in 45..MAX_BYTES || !input.copyOfRange(0,8).contentEquals(signature))
            throw IOException("Invalid PNG signature or size")
        fun u(at: Int) = input[at].toInt() and 255
        fun u32(at: Int): Long = (0..3).fold(0L) { a,i -> (a shl 8) or u(at+i).toLong() }
        val out = ByteArray(input.size)
        val decoded = ByteArray(32768)
        val inflater = Inflater()
        signature.copyInto(out)
        var written = 8
        var pos = 8
        var count = 0
        var width = 0
        var height = 0
        var color = -1
        var palette = 0
        var transparency = false
        var data = false
        var dataEnded = false
        var rowBytes = 0
        var expected = 0L
        var expanded = 0L
        try {
            while (pos < input.size) {
                check()
                if (++count > 1024 || input.size-pos < 12) throw IOException("PNG chunk bound")
                val length = u32(pos)
                if (length > input.size-pos-12L) throw IOException("PNG chunk length")
                val n = length.toInt()
                val at = pos+8
                val end = at+n+4
                val type = String(input,pos+4,4,Charsets.US_ASCII)
                if (type.any { it !in 'A'..'Z' && it !in 'a'..'z' } || type[2] !in 'A'..'Z')
                    throw IOException("Invalid PNG chunk type")
                val crc = CRC32().apply { update(input,pos+4,n+4) }
                if (crc.value != u32(at+n)) throw IOException("PNG chunk CRC")
                if (count == 1 && type != "IHDR") throw IOException("Missing PNG header")
                if (data && type != "IDAT") dataEnded = true
                var keep = false
                when (type) {
                    "IHDR" -> {
                        if (count != 1 || n != 13) throw IOException("Invalid PNG header")
                        val w = u32(at)
                        val h = u32(at+4)
                        color = u(at+9)
                        if (w !in 1L..MAX_EDGE.toLong() || h !in 1L..MAX_EDGE.toLong() ||
                            w*h > MAX_PIXELS || u(at+8) != 8 || u(at+10) != 0 ||
                            u(at+11) != 0 || u(at+12) != 0) throw IOException("Unsupported PNG dimensions or encoding")
                        width = w.toInt()
                        height = h.toInt()
                        val channels = when (color) {
                            0,3 -> 1
                            2 -> 3
                            4 -> 2
                            6 -> 4
                            else -> throw IOException("Unsupported PNG color")
                        }
                        rowBytes = 1+width*channels
                        expected = rowBytes.toLong()*height
                        keep = true
                    }
                    "PLTE" -> {
                        if (data || transparency || palette != 0 || n !in 3..768 || n%3 != 0 ||
                            color !in setOf(2,3,6)) throw IOException("Invalid PNG palette")
                        palette = n/3
                        keep = color == 3
                    }
                    "tRNS" -> {
                        if (data || transparency ||
                            !(when (color) {
                                0 -> n == 2 && u(at) == 0
                                2 -> n == 6 && u(at) == 0 && u(at+2) == 0 && u(at+4) == 0
                                3 -> n in 1..palette
                                else -> false
                            })) throw IOException("Invalid PNG transparency")
                        transparency = true
                        keep = true
                    }
                    "IDAT" -> {
                        if (dataEnded || (color == 3 && palette == 0) || n == 0 || inflater.finished())
                            throw IOException("Invalid PNG data sequence")
                        data = true
                        inflater.setInput(input,at,n)
                        while (!inflater.needsInput() && !inflater.finished()) {
                            check()
                            val produced = try { inflater.inflate(decoded) }
                                catch (e: DataFormatException) { throw IOException("Invalid PNG zlib",e) }
                            if (produced == 0 && !inflater.needsInput() && !inflater.finished())
                                throw IOException("PNG inflate stalled")
                            if (produced.toLong() > expected-expanded) throw IOException("PNG expanded bound")
                            var rowStart = ((rowBytes-expanded%rowBytes)%rowBytes).toInt()
                            while (rowStart < produced) {
                                if ((decoded[rowStart].toInt() and 255) > 4) throw IOException("PNG row filter")
                                rowStart += rowBytes
                            }
                            expanded += produced
                        }
                        if (inflater.finished() && inflater.remaining != 0) throw IOException("Trailing PNG zlib data")
                        keep = true
                    }
                    "IEND" -> {
                        if (n != 0 || !data || !inflater.finished() || expanded != expected || end != input.size)
                            throw IOException("Incomplete PNG or trailing bytes")
                        input.copyInto(out,written,pos,end)
                        written += end-pos
                        check()
                        return Clean(out.copyOf(written),width,height)
                    }
                    "acTL","fcTL","fdAT" -> throw IOException("Animated PNG unsupported")
                    else -> if (type[0] in 'A'..'Z') throw IOException("Unknown PNG critical chunk")
                }
                if (keep) {
                    input.copyInto(out,written,pos,end)
                    written += end-pos
                }
                pos = end
            }
            throw IOException("Missing PNG end")
        } finally {
            inflater.end()
            decoded.fill(0)
            out.fill(0)
        }
    }
}
