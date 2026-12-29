package com.decopa.filerion.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class JpegOrientationTest {
    private fun tiff(value: Int, order: ByteOrder = ByteOrder.LITTLE_ENDIAN,
                     duplicate: Boolean = false, type: Int = 3, count: Int = 1): ByteArray {
        val n = if (duplicate) 2 else 1
        return ByteBuffer.allocate(8+2+n*12+4).order(order).apply {
            if (order == ByteOrder.LITTLE_ENDIAN) put(byteArrayOf(73,73))
            else put(byteArrayOf(77,77))
            putShort(42); putInt(8); putShort(n.toShort())
            repeat(n) {
                putShort(0x0112); putShort(type.toShort()); putInt(count)
                putShort(value.toShort()); putShort(0)
            }
            putInt(0)
        }.array()
    }
    private fun app1(tiff: ByteArray): ByteArray {
        val n = tiff.size+8
        return byteArrayOf(0xff.toByte(),0xe1.toByte(),(n shr 8).toByte(),n.toByte(),
            69,120,105,102,0,0)+tiff
    }
    private fun jpeg(vararg segments: ByteArray) =
        byteArrayOf(0xff.toByte(),0xd8.toByte()) +
            segments.fold(byteArrayOf()) { a,b -> a+b } +
            byteArrayOf(0xff.toByte(),0xda.toByte(),0,2)

    @Test fun readsOnlyDeclaredIfd0OrientationInBothByteOrdersWithoutChangingBytes() {
        for (order in listOf(ByteOrder.LITTLE_ENDIAN,ByteOrder.BIG_ENDIAN)) {
            for (value in 1..8) {
                val bytes = jpeg(app1(tiff(value,order)))
                val original = bytes.copyOf()
                assertEquals(value.toInt(),JpegOrientation.read(bytes)?.toInt() ?: -1)
                assertArrayEquals(original,bytes)
            }
        }
        val expected = mapOf(
            1 to listOf(1f,0f,0f,0f,1f,0f),
            2 to listOf(-1f,0f,40f,0f,1f,0f),
            3 to listOf(-1f,0f,40f,0f,-1f,20f),
            4 to listOf(1f,0f,0f,0f,-1f,20f),
            5 to listOf(0f,1f,0f,1f,0f,0f),
            6 to listOf(0f,-1f,20f,1f,0f,0f),
            7 to listOf(0f,-1f,20f,-1f,0f,40f),
            8 to listOf(0f,1f,0f,-1f,0f,40f))
        for (orientation in 1..8) {
            val transform = requireNotNull(JpegOrientation.displayTransform(orientation,40,20))
            assertEquals(expected.getValue(orientation),transform.values.take(6))
            assertEquals(if (orientation >= 5) PreviewDimensions(20,40)
                else PreviewDimensions(40,20),transform.dimensions)
        }
        assertNull(JpegOrientation.displayTransform(0,40,20))
        assertNull(JpegOrientation.displayTransform(9,40,20))
        assertNull(JpegOrientation.displayTransform(6,0,20))
        assertNull(JpegOrientation.displayTransform(6,40,-1))
        assertNull(JpegOrientation.read(jpeg()))
        val xmp = byteArrayOf(0xff.toByte(),0xe1.toByte(),0,3,42)
        assertEquals(6,JpegOrientation.read(jpeg(xmp,app1(tiff(6)))) ?: -1)
    }

    @Test fun malformedAmbiguousAndOutOfBudgetMetadataNeverBecomesOrientation() {
        val good = app1(tiff(6))
        assertNull(JpegOrientation.read(jpeg(good,good)))
        assertNull(JpegOrientation.read(jpeg(app1(tiff(6,duplicate=true)))))
        assertNull(JpegOrientation.read(jpeg(app1(tiff(9)))))
        assertNull(JpegOrientation.read(jpeg(app1(tiff(6,type=4)))))
        assertNull(JpegOrientation.read(jpeg(app1(tiff(6,count=2)))))
        val badOffset = tiff(6).apply { fill(0xff.toByte(),4,8) }
        assertNull(JpegOrientation.read(jpeg(app1(badOffset))))
        val valid = jpeg(good)
        for (n in 0 until valid.size) assertNull(JpegOrientation.read(valid.copyOf(n)))
        val filler = byteArrayOf(0xff.toByte(),0xe0.toByte(),0,2)
        assertNull(JpegOrientation.read(jpeg(*Array(256){ filler },good)))
        assertNull(JpegOrientation.read(ByteArray(ImagePreviewPolicy.MAX_BYTES+1)))
    }
}
