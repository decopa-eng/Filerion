package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class ImagePreviewPolicyTest {
    private fun entry(mime: String?, size: Long? = null) = DirectoryEntry("id", "image", mime, size, null)
    private fun eligible(e: DirectoryEntry) = ImagePreviewPolicy.eligible(e, DirectoryResult.Entries(listOf(e), true))
    private fun expectIo(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        throw AssertionError("Expected IOException")
    }

    @Test fun exactImageTypesOnly() {
        for (mime in listOf("image/jpeg", "image/png", "image/webp")) assertTrue(eligible(entry(mime)))
        for (mime in listOf(null, "image/svg+xml", "image/gif", "image/*", "image/heic", "text/plain")) {
            assertFalse(eligible(entry(mime)))
        }
    }
    @Test fun observedObjectAndDeclaredSizeRequiredWhenKnown() {
        val e = entry("image/jpeg", 1)
        assertFalse(ImagePreviewPolicy.eligible(e.copy(), DirectoryResult.Entries(listOf(e), true)))
        val listing = DirectoryResult.Entries(listOf(e),false)
        assertFalse(ImagePreviewPolicy.eligible(e,listing.copy(entries=listOf(e,e))))
        assertFalse(ImagePreviewPolicy.eligible(e,listing.copy(entries=listOf(e.copy(displayName="alias"),e))))
        val others = List(DirectoryListing.MAX_ENTRIES-1) { e.copy(documentId="other-$it") }
        assertTrue(ImagePreviewPolicy.eligible(e,listing.copy(entries=others+e)))
        assertFalse(ImagePreviewPolicy.eligible(e,listing.copy(entries=others+e+e.copy(documentId="extra"))))
        assertFalse(eligible(entry("image/jpeg", 0)))
        assertFalse(eligible(entry("image/jpeg", ImagePreviewPolicy.MAX_BYTES.toLong() + 1)))
        assertTrue(eligible(entry("image/jpeg", ImagePreviewPolicy.MAX_BYTES.toLong())))
    }
    @Test fun smallImagesAreNotUpscaled() {
        assertEquals(PreviewDimensions(320, 200), ImagePreviewPolicy.dimensions(320, 200))
        assertEquals(PreviewDimensions(1, 1), ImagePreviewPolicy.dimensions(1, 1))
    }
    @Test fun landscapeAndPortraitAspectBound() {
        assertEquals(PreviewDimensions(1024, 768), ImagePreviewPolicy.dimensions(4000, 3000))
        assertEquals(PreviewDimensions(768, 1024), ImagePreviewPolicy.dimensions(3000, 4000))
        assertEquals(PreviewDimensions(1024, 1), ImagePreviewPolicy.dimensions(16384, 1))
    }
    @Test fun rejectsExcessiveDimensionsAndPixelCount() {
        for ((w, h) in listOf(0 to 1, -1 to 1, 16385 to 1, 16384 to 16384, Int.MAX_VALUE to Int.MAX_VALUE)) {
            expectIo { ImagePreviewPolicy.dimensions(w, h) }
        }
        assertEquals(PreviewDimensions(1024, 1024), ImagePreviewPolicy.dimensions(8192, 8192))
    }
    @Test fun decoderOutputMustMatchPlanAndAllocationBound() {
        val target = PreviewDimensions(1024, 512)
        ImagePreviewPolicy.validateDecoded(1024, 512, 2097152, target)
        expectIo { ImagePreviewPolicy.validateDecoded(512, 1024, 2097152, target) }
        // EXIF orientations 5–8 transpose final bitmap axes. Admit only
        // the exact swapped target when the parsed orientation authorizes it.
        ImagePreviewPolicy.validateDecoded(512,1024,2097152,target,allowQuarterTurnSwap=true)
        expectIo { ImagePreviewPolicy.validateDecoded(512,1024,2097152,target) }
        expectIo { ImagePreviewPolicy.validateDecoded(512,1023,2097152,target,allowQuarterTurnSwap=true) }
        expectIo { ImagePreviewPolicy.validateDecoded(512,1024,ImagePreviewPolicy.MAX_OUTPUT_BYTES+1,
            target,allowQuarterTurnSwap=true) }
        expectIo { ImagePreviewPolicy.validateDecoded(1024,512,ImagePreviewPolicy.MAX_OUTPUT_BYTES + 1, target) }
        expectIo { ImagePreviewPolicy.validateDecoded(1024, 512, 0, target) }
    }
    @Test fun preservesExactEncodedBytesAndRejectsEmpty() {
        val bytes = byteArrayOf(1, 2, 3)
        assertArrayEquals(bytes, ImagePreviewPolicy.read({ ByteArrayInputStream(bytes) }))
        expectIo { ImagePreviewPolicy.read({ ByteArrayInputStream(byteArrayOf()) }) }
    }
    @Test fun exactEncodedLimitAccepted() {
        val bytes = ByteArray(ImagePreviewPolicy.MAX_BYTES) { 7 }
        assertArrayEquals(bytes, ImagePreviewPolicy.read({ ByteArrayInputStream(bytes) }))
    }
    @Test fun oversizedStreamBoundedAndClosed() {
        var consumed = 0
        var closed = false
        val stream = object : InputStream() {
            override fun read() = error("Bulk read expected")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                consumed += len
                return len
            }
            override fun close() { closed = true }
        }
        expectIo { ImagePreviewPolicy.read({ stream }) }
        assertEquals(ImagePreviewPolicy.MAX_BYTES + 1, consumed)
        assertTrue(closed)
    }
    @Test fun cancellationBeforeOpenAndDuringReadCloses() {
        expectIo { ImagePreviewPolicy.read({ error("Must not open") }, { true }) }
        var cancelled = false
        var closed = false
        val stream = object : ByteArrayInputStream(byteArrayOf(1)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                cancelled = true
                return super.read(b, off, len)
            }
            override fun close() { closed = true }
        }
        expectIo { ImagePreviewPolicy.read({ stream }, { cancelled }) }
        assertTrue(closed)
    }
    @Test fun zeroProgressFails() {
        val stream = object : InputStream() {
            override fun read() = 0
            override fun read(b: ByteArray, off: Int, len: Int) = 0
        }
        expectIo { ImagePreviewPolicy.read({ stream }) }
    }

    @Test fun temporaryEncodedBufferClearedOnSuccessErrorAndCancellation() {
        fun inspect(payload: ByteArray, cancel: Boolean = false): ByteArray? {
            var borrowed: ByteArray? = null
            var closed = false
            val input = object : ByteArrayInputStream(payload) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    borrowed = b
                    return super.read(b, off, len)
                }
                override fun close() { closed = true; super.close() }
            }
            try {
                return ImagePreviewPolicy.read({ input }, { cancel && closed })
            } catch (_: IOException) {
                return null
            } finally {
                assertTrue(closed)
                assertTrue(requireNotNull(borrowed).all { it == 0.toByte() })
            }
        }
        val payload = byteArrayOf(1,2,3,4)
        assertArrayEquals(payload, requireNotNull(inspect(payload)))
        assertNull(inspect(byteArrayOf()))
        assertNull(inspect(payload, cancel = true))
    }

    @Test fun knownEncodedLengthMismatchFailsBeforeDecodeAndWipesBuffer() {
        val payload = byteArrayOf(1,2,3)
        var exactBuffer: ByteArray? = null
        val exact = ImagePreviewPolicy.readObserved({ object : ByteArrayInputStream(payload) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                exactBuffer = b
                return super.read(b,off,len)
            }
        } },3)
        assertArrayEquals(payload,exact)
        assertEquals(4,requireNotNull(exactBuffer).size)
        assertTrue(requireNotNull(exactBuffer).all { it == 0.toByte() })
        assertArrayEquals(payload,ImagePreviewPolicy.readObserved({ ByteArrayInputStream(payload) },null))
        for (closeFails in listOf(false,true)) {
            var closed = false
            var scratch: ByteArray? = null
            val stream = object : ByteArrayInputStream(payload) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    scratch = b
                    return super.read(b,off,len)
                }
                override fun close() {
                    closed = true
                    if (closeFails) throw IOException("close failed")
                }
            }
            expectIo { ImagePreviewPolicy.readObserved({ stream },3) { closed } }
            assertTrue(closed)
            assertEquals(4,requireNotNull(scratch).size)
            assertTrue(requireNotNull(scratch).all { it == 0.toByte() })
        }
        for (length in listOf(2L,4L)) {
            var borrowed: ByteArray? = null
            var closed = false
            val stream = object : ByteArrayInputStream(payload) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    borrowed = b
                    return super.read(b,off,len)
                }
                override fun close() { closed = true; super.close() }
            }
            expectIo { ImagePreviewPolicy.readObserved({ stream },length) }
            assertTrue(closed)
            assertEquals(length.toInt()+1,requireNotNull(borrowed).size)
            assertTrue(requireNotNull(borrowed).all { it == 0.toByte() })
        }
        for (length in listOf(-1L,0L,ImagePreviewPolicy.MAX_BYTES.toLong()+1))
            expectIo { ImagePreviewPolicy.readObserved({ error("Must not open") },length) }
    }
}
