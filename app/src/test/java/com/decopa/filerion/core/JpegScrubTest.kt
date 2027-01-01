package com.decopa.filerion.core

import java.io.IOException
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import org.junit.Assert.*
import org.junit.Test

class JpegScrubTest {
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }
    private fun jpeg(): ByteArray = ByteArrayOutputStream().use { out ->
        val image = BufferedImage(16,8,BufferedImage.TYPE_INT_RGB)
        image.setRGB(0,0,0x00ff00)
        assertTrue(ImageIO.write(image,"jpeg",out))
        out.toByteArray()
    }
    private fun segment(marker: Int,value: String): ByteArray {
        val b = value.toByteArray()
        val size = b.size+2
        return byteArrayOf(0xff.toByte(),marker.toByte(),(size shr 8).toByte(),size.toByte())+b
    }
    @Test fun stripsApplicationAndCommentSegmentsAndKeepsDecodablePixels() {
        val original = jpeg()
        val extra = segment(0xe1,"Exif GPS private thumbnail")+
            segment(0xe1,"XMP location")+segment(0xed,"IPTC")+segment(0xef,"unknown private")+
            segment(0xfe,"comment")
        val injected = original.copyOfRange(0,2)+extra+original.copyOfRange(2,original.size)
        val clean = JpegScrub.strip(injected)
        assertArrayEquals(JpegScrub.strip(original),clean)
        assertArrayEquals(clean,JpegScrub.strip(clean))
        val first = ImageIO.read(ByteArrayInputStream(original))
        val second = ImageIO.read(ByteArrayInputStream(clean))
        assertEquals(first.width,second.width)
        assertEquals(first.height,second.height)
        assertArrayEquals(first.getRGB(0,0,16,8,null,0,16),second.getRGB(0,0,16,8,null,0,16))
    }
    @Test fun rejectsUnsupportedEnvelopeTrailingDataAndUnsafeName() {
        val valid = jpeg()
        reject { JpegScrub.strip(valid+byteArrayOf(1)) }
        reject { JpegScrub.strip(valid.copyOf(valid.size-2)) }
        reject { JpegScrub.strip(valid.copyOfRange(0,2)+byteArrayOf(0xff.toByte(),0xe1.toByte(),0xff.toByte(),0xff.toByte())+
            valid.copyOfRange(2,valid.size)) }
        reject { JpegScrub.strip(valid,{ true }) }
        JpegScrub.EncodingBuffer().use { buffer ->
            reject { buffer.write(ByteArray(JpegScrub.MAX_ENCODED+1)) }
        }
        assertEquals("photo_clean.jpg",JpegScrub.outputName("photo.JPG"))
        assertNull(JpegScrub.outputName("../photo.jpg"))
        assertNull(JpegScrub.outputName(".jpeg"))
        assertNull(JpegScrub.outputName("photo.png"))
    }
}
