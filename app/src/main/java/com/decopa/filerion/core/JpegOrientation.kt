package com.decopa.filerion.core

/**
 * Narrow read-only JPEG APP1/Exif IFD0 orientation observation.
 * No thumbnail, nested IFD, GPS, timestamp, strings or external offsets followed.
 * Null means absent, malformed, ambiguous or outside the bounded inspection.
 * Never determines decoder rotation or claims a complete EXIF parse.
 */
internal object JpegOrientation {
    /** EXIF IFD0 orientation -> exact source-pixel affine transform.
     * Matrix maps source pixel coordinates into positive display bounds. */
    internal data class DisplayTransform(
        val values: FloatArray, val dimensions: PreviewDimensions
    )

    fun displayTransform(orientation: Int, width: Int, height: Int): DisplayTransform? {
        if (orientation !in 1..8 || width < 1 || height < 1) return null
        val swapped = orientation >= 5
        val w = width.toFloat()
        val h = height.toFloat()
        val values = when (orientation) {
            1 -> floatArrayOf(1f,0f,0f, 0f,1f,0f, 0f,0f,1f)
            2 -> floatArrayOf(-1f,0f,w, 0f,1f,0f, 0f,0f,1f)
            3 -> floatArrayOf(-1f,0f,w, 0f,-1f,h, 0f,0f,1f)
            4 -> floatArrayOf(1f,0f,0f, 0f,-1f,h, 0f,0f,1f)
            5 -> floatArrayOf(0f,1f,0f, 1f,0f,0f, 0f,0f,1f)
            6 -> floatArrayOf(0f,-1f,h, 1f,0f,0f, 0f,0f,1f)
            7 -> floatArrayOf(0f,-1f,h, -1f,0f,w, 0f,0f,1f)
            else -> floatArrayOf(0f,1f,0f, -1f,0f,w, 0f,0f,1f)
        }
        return DisplayTransform(values,if (swapped) PreviewDimensions(height,width)
            else PreviewDimensions(width,height))
    }
    private const val MAX_MARKERS = 256
    private const val MAX_FIELDS = 512

    fun read(bytes: ByteArray): Int? {
        if (bytes.size !in 4..ImagePreviewPolicy.MAX_BYTES) return null
        fun u8(p: Int) = bytes[p].toInt() and 255
        if (u8(0) != 255 || u8(1) != 216) return null
        var p = 2
        var seenExif = false
        var orientation: Int? = null
        repeat(MAX_MARKERS) {
            if (p >= bytes.size || u8(p++) != 255) return null
            while (p < bytes.size && u8(p) == 255) p++
            if (p >= bytes.size) return null
            val marker = u8(p++)
            // Only inspect marker segments before the first entropy-coded scan.
            // EOI before any scan is not a qualified JPEG header.
            if (marker == 218) {
                if (p > bytes.size - 2) return null
                val length = (u8(p) shl 8) or u8(p + 1)
                return if (length >= 2 && length <= bytes.size - p) orientation else null
            }
            if (marker == 0 || marker == 216 || marker == 217 ||
                marker == 1 || marker in 208..215) return null
            if (p > bytes.size - 2) return null
            val length = (u8(p) shl 8) or u8(p + 1)
            if (length < 2 || length > bytes.size - p) return null
            val start = p + 2
            val end = p + length
            if (marker == 225 && end - start >= 6 &&
                u8(start) == 69 && u8(start+1) == 120 && u8(start+2) == 105 &&
                u8(start+3) == 102 && u8(start+4) == 0 && u8(start+5) == 0) {
                if (seenExif) return null
                seenExif = true
                orientation = readIfd0(bytes,start+6,end) ?: return null
            }
            p = end
        }
        return null
    }

    private fun readIfd0(bytes: ByteArray, base: Int, end: Int): Int? {
        if (end - base < 8) return null
        fun u8(p: Int) = bytes[p].toInt() and 255
        val little = when {
            u8(base)==73 && u8(base+1)==73 -> true
            u8(base)==77 && u8(base+1)==77 -> false
            else -> return null
        }
        fun u16(p: Int) = if (little) u8(p) or (u8(p+1) shl 8)
            else (u8(p) shl 8) or u8(p+1)
        fun u32(p: Int): Long {
            var v = 0L
            for (i in 0..3) v = (v shl 8) or u8(p + if (little) 3-i else i).toLong()
            return v
        }
        if (u16(base+2)!=42) return null
        val offset = u32(base+4)
        if (offset < 8 || offset > (end-base-2).toLong() || offset % 2 != 0L) return null
        val ifd = base + offset.toInt()
        val count = u16(ifd)
        // Include the four-byte next-IFD pointer in structural bounds but
        // deliberately do not follow it, or any other tag's value pointer.
        if (count !in 1..MAX_FIELDS || end-ifd < 2+count*12+4) return null
        var orientation: Int? = null
        for (i in 0 until count) {
            val p = ifd+2+i*12
            if (u16(p) != 0x0112) continue
            if (orientation != null || u16(p+2)!=3 || u32(p+4)!=1L) return null
            orientation = u16(p+8).takeIf { it in 1..8 } ?: return null
        }
        return orientation
    }
}
