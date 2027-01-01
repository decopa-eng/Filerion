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
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }
    @Test fun plainAndCompressedSelectionBindsEntireArchive() {
        val content = "Türkçe".toByteArray()
        val plain = tar(member("./",byteArrayOf(),53),member("folder/",byteArrayOf(),53),
            member("folder/a.txt",content),member("empty",byteArrayOf()))
        for (z in listOf(false,true)) {
            val bytes = if (z) gzip(plain) else plain
            val observation = read(bytes,z)
            assertEquals(listOf("folder","folder/a.txt","empty"),observation.value.map { it.name })
            val chosen = observation.value[1]
            TarArchive.extract({ ByteArrayInputStream(bytes) },bytes.size.toLong(),z,{ false },
                observation.evidence,chosen) { open,_ -> assertArrayEquals(content,open().use { it.readBytes() }) }
            val changed = tar(member("./",byteArrayOf(),53),member("folder/",byteArrayOf(),53),
                member("folder/a.txt",content),member("empty",byteArrayOf(1)))
            val next = if (z) gzip(changed) else changed
            reject { TarArchive.extract({ ByteArrayInputStream(next) },next.size.toLong(),z,{ false },
                observation.evidence,chosen) { open,_ -> open().use { it.readBytes() } } }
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
