package com.decopa.filerion.core

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.zip.CRC32
import javax.imageio.ImageIO
import org.junit.Assert.*
import org.junit.Test

class PngScrubTest {
    private fun png(): ByteArray = ByteArrayOutputStream().use { out ->
        val image = BufferedImage(8,4,BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0,0,0x80402010.toInt())
        image.setRGB(1,0,0xff0080ff.toInt())
        assertTrue(ImageIO.write(image,"png",out))
        out.toByteArray()
    }
    private fun chunk(type: String,data: ByteArray): ByteArray = ByteArrayOutputStream().use { out ->
        val name = type.toByteArray(Charsets.US_ASCII)
        DataOutputStream(out).use { d ->
            d.writeInt(data.size)
            d.write(name)
            d.write(data)
            d.writeInt(CRC32().apply { update(name); update(data) }.value.toInt())
        }
        out.toByteArray()
    }
    private fun insert(bytes: ByteArray,extra: ByteArray) = bytes.copyOfRange(0,33)+extra+bytes.copyOfRange(33,bytes.size)
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }
    @Test fun preservesExactImageDataAndDropsAncillaryMetadata() {
        val base = png()
        val tagged = insert(base,chunk("tEXt","Author\u0000private".toByteArray())+
            chunk("iTXt","metadata".toByteArray())+chunk("eXIf",byteArrayOf(1,2,3))+
            chunk("vpAg",byteArrayOf(5,6)))
        val clean = PngScrub.strip(tagged)
        assertEquals(8,clean.width)
        assertEquals(4,clean.height)
        assertArrayEquals(PngScrub.strip(base).bytes,clean.bytes)
        assertArrayEquals(clean.bytes,PngScrub.strip(clean.bytes).bytes)
        val before = ImageIO.read(ByteArrayInputStream(base))
        val after = ImageIO.read(ByteArrayInputStream(clean.bytes))
        assertArrayEquals(before.getRGB(0,0,8,4,null,0,8),after.getRGB(0,0,8,4,null,0,8))
    }
    @Test fun rejectsCorruptAnimatedUnknownCriticalAndTrailingData() {
        val base = png()
        reject { PngScrub.strip(base+byteArrayOf(1)) }
        reject { PngScrub.strip(base.copyOf(base.size-1)) }
        reject { PngScrub.strip(insert(base,chunk("acTL",ByteArray(8)))) }
        reject { PngScrub.strip(insert(base,chunk("ABCD",byteArrayOf(1)))) }
        reject { PngScrub.strip(insert(base,chunk("tEXt",byteArrayOf(1)).also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() })) }
        reject { PngScrub.strip(base,{ true }) }
        val idatAt = 33
        val length = java.nio.ByteBuffer.wrap(base,idatAt,4).int
        assertEquals("IDAT",String(base,idatAt+4,4,Charsets.US_ASCII))
        val payload = base.copyOfRange(idatAt+8,idatAt+8+length)
        reject { PngScrub.strip(base.copyOfRange(0,idatAt)+chunk("IDAT",payload+byteArrayOf(1))+
            base.copyOfRange(idatAt+12+length,base.size)) }
        assertEquals("photo_clean.png",PngScrub.outputName("photo.PNG"))
        assertNull(PngScrub.outputName("../photo.png"))
    }
}
