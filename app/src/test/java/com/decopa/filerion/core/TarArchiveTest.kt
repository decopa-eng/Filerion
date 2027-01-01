package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPOutputStream
import org.junit.Assert.*
import org.junit.Test

class TarArchiveTest {
    private fun member(name: String,data: ByteArray,type: Int = 48): ByteArray {
        val h = ByteArray(512)
        fun field(at: Int,value: String) { value.toByteArray().copyInto(h,at) }
        field(0,name)
        field(124,data.size.toString(8).padStart(11,'0'))
        h[156] = type.toByte()
        field(257,"ustar")
        field(263,"00")
        for (i in 148..155) h[i] = 32
        field(148,h.sumOf { it.toInt() and 255 }.toString(8).padStart(6,'0'))
        h[154] = 0
        return h+data+ByteArray((512-data.size%512)%512)
    }
    private fun tar(vararg entries: ByteArray) = entries.fold(ByteArray(0)) { a,b -> a+b }+ByteArray(1024)
    private fun gzip(data: ByteArray) = ByteArrayOutputStream().apply {
        GZIPOutputStream(this).use { it.write(data) }
    }.toByteArray()
    private fun read(data: ByteArray,z: Boolean = false) =
        TarArchive.read({ ByteArrayInputStream(data) },data.size.toLong(),z,{ false })
    private fun reject(label: String = "invalid TAR archive",action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException: $label")
    }
    @Test fun plainAndCompressedSelectionBindsEntireArchive() {
        val content = "Türkçe".toByteArray()
        val plain = tar(member("./",byteArrayOf(),53),member("folder/",byteArrayOf(),53),
            member("folder/a.txt",content),member("empty",byteArrayOf()))
        for (z in listOf(false,true)) {
            val bytes = if (z) gzip(plain) else plain
            val observation = read(bytes,z)
            assertEquals(listOf("folder","folder/a.txt","empty"),observation.value.map { it.name })
            val labels = observation.value.map(ZipMemberView::tarLabel)
            assertEquals(listOf(0,1),ZipMemberView.matchingIndices(labels,"FOLDER"))
            val matches = ZipMemberView.matchingIndices(labels,"A.TXT")!!
            assertEquals(listOf(1),matches)
            assertEquals(2,observation.value[matches.single()].index)
            assertEquals(emptyList<Int>(),ZipMemberView.matchingIndices(labels,".*"))
            assertNull(ZipMemberView.matchingIndices(labels,"\n"))
            val fullName = "a".repeat(155)+"/"+"b".repeat(96)+".txt"
            assertEquals(fullName,ZipMemberView.tarLabel(TarMember(0,fullName,false,1)))
            assertEquals(listOf(0),ZipMemberView.matchingIndices(listOf(fullName),".txt"))
            val chosen = observation.value[1]
            TarArchive.extract({ ByteArrayInputStream(bytes) },bytes.size.toLong(),z,{ false },
                observation.evidence,chosen) { open,_ -> assertArrayEquals(content,open().use { it.readBytes() }) }
            // Scalar and bulk reads must share the same member budget and EOF.
            TarArchive.extract({ ByteArrayInputStream(bytes) },bytes.size.toLong(),z,{ false },
                observation.evidence,chosen) { open,_ ->
                open().use { input ->
                    assertEquals(content[0].toInt() and 255,input.read())
                    assertArrayEquals(content.copyOfRange(1,content.size),input.readBytes())
                    assertEquals(-1,input.read())
                }
            }
            // Consuming the declared byte count is insufficient without EOF.
            reject("missing member EOF, gzip=$z") { TarArchive.extract({ ByteArrayInputStream(bytes) },bytes.size.toLong(),z,{ false },
                observation.evidence,chosen) { open,_ ->
                open().use { input ->
                    val buffer = ByteArray(content.size)
                    var count = 0
                    while (count < buffer.size) {
                        val n = input.read(buffer,count,buffer.size-count)
                        assertTrue(n > 0)
                        count += n
                    }
                    assertArrayEquals(content,buffer)
                }
            } }
            var retained: java.io.InputStream? = null
            var lateOpen: (() -> java.io.InputStream)? = null
            reject("consumer abort, gzip=$z") { TarArchive.extract({ ByteArrayInputStream(bytes) },bytes.size.toLong(),z,{ false },
                observation.evidence,chosen) { open,_ ->
                lateOpen = open
                retained = open()
                assertTrue(retained!!.read() >= 0)
                throw IOException("Consumer abort")
            } }
            reject("late scalar read, gzip=$z") { retained!!.read() }
            reject("late bulk read, gzip=$z") { retained!!.read(ByteArray(1),0,1) }
            reject("late open, gzip=$z") { lateOpen!!() }
            val changed = tar(member("./",byteArrayOf(),53),member("folder/",byteArrayOf(),53),
                member("folder/a.txt",content),member("empty",byteArrayOf(1)))
            val next = if (z) gzip(changed) else changed
            reject("changed archive, gzip=$z") { TarArchive.extract({ ByteArrayInputStream(next) },next.size.toLong(),z,{ false },
                observation.evidence,chosen) { open,_ -> open().use { it.readBytes() } } }
        }
    }
    @Test fun literalTextRequiresWholeReviewedArchiveAndStrictUtf8() {
        val longText = "x".repeat(PlainTextPreview.MAX_CHARS+1).toByteArray()
        val plain = tar(member("a.TXT","Türkçe".toByteArray()),member("empty.md",byteArrayOf()),
            member("long.log",longText),member("bad.txt",byteArrayOf(0xc3.toByte())),
            member("large.txt",ByteArray(PlainTextPreview.MAX_BYTES+1)),member("binary.bin",byteArrayOf(1)))
        for (z in listOf(false,true)) {
            val bytes = if (z) gzip(plain) else plain
            val observation = read(bytes,z)
            fun preview(index: Int) = TarArchive.readMemberText({ ByteArrayInputStream(bytes) },
                bytes.size.toLong(),z,{ false },observation.evidence,observation.value[index])
            assertEquals("Türkçe",preview(0).text)
            assertEquals("",preview(1).text)
            assertEquals(PlainTextPreview.MAX_CHARS,preview(2).text.length)
            assertTrue(preview(2).truncated)
            for (index in 3..5) reject { preview(index) }
            val changedPlain = plain.copyOf().also { it[512] = 'X'.code.toByte() }
            val changed = if (z) gzip(changedPlain) else changedPlain
            reject { TarArchive.readMemberText({ ByteArrayInputStream(changed) },changed.size.toLong(),
                z,{ false },observation.evidence,observation.value[0]) }
        }
    }

    @Test fun rejectsUnsafeAmbiguousUnsupportedAndTruncatedArchives() {
        val data = byteArrayOf(1)
        for (name in listOf("../escape","/absolute","folder/../file","A\\B","CON"))
            reject { read(tar(member(name,data))) }
        reject { read(tar(member("x",data),member("X",data))) }
        reject { read(tar(member("a",data),member("a/b",data))) }
        reject { read(tar(member("link",byteArrayOf(),50))) }
        reject { read(tar(member("pax",data,120))) }
        val valid = tar(member("x",data))
        reject { read(valid.copyOf().also { it[1] = 1 }) }
        reject { read(valid.copyOf(valid.size-512)) }
        reject { read(valid+byteArrayOf(0)) }
        reject { read(gzip(valid)+gzip(valid),true) }
        reject { TarArchive.read({ ByteArrayInputStream(valid) },valid.size.toLong(),false,{ true }) }
    }
}
