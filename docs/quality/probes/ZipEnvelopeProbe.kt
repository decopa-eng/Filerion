package com.decopa.filerion.probe

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Feasibility probe only: no extraction, name/path handling, local-header or CRC verification.
private const val MAX_ARCHIVE = 32L * 1024 * 1024
private const val MAX_CENTRAL = 1024L * 1024
private const val MAX_ENTRIES = 512
private data class Envelope(val entries: Int, val centralBytes: Long)
private fun reject(reason: String): Nothing = throw IOException(reason)
private fun ByteArray.u16(i: Int): Int = (this[i].toInt() and 255) or ((this[i+1].toInt() and 255) shl 8)
private fun ByteArray.u32(i: Int): Long = u16(i).toLong() or (u16(i+2).toLong() shl 16)
private fun FileChannel.readAt(pos: Long, size: Int): ByteArray {
    val out = ByteArray(size)
    val buffer = ByteBuffer.wrap(out)
    var offset = pos
    while (buffer.hasRemaining()) {
        val n = read(buffer, offset)
        if (n <= 0) reject("short read")
        offset += n
    }
    return out
}
private fun inspect(path: Path, cancelled: () -> Boolean = { false }): Envelope =
    FileChannel.open(path).use { file ->
        val size = file.size()
        if (size !in 22..MAX_ARCHIVE) reject("archive size")
        if (cancelled()) reject("cancelled")
        val tail = file.readAt(size - minOf(size, 65557), minOf(size, 65557).toInt())
        var found = -1
        for (i in tail.size-22 downTo 0) {
            if (tail.u32(i) == 0x06054b50L && i+22+tail.u16(i+20) == tail.size) {
                if (found >= 0) reject("ambiguous EOCD")
                found = i
            }
        }
        if (found < 0) reject("missing EOCD")
        val count = tail.u16(found+10)
        if (tail.u16(found+4) != 0 || tail.u16(found+6) != 0 || tail.u16(found+8) != count) reject("multi disk")
        val bytes = tail.u32(found+12)
        val offset = tail.u32(found+16)
        val end = size-tail.size+found
        if (count > MAX_ENTRIES || bytes > MAX_CENTRAL || offset > end || bytes != end-offset) reject("central bound")
        var cursor = offset
        repeat(count) {
            if (cancelled()) reject("cancelled")
            if (end-cursor < 46) reject("short central record")
            val head = file.readAt(cursor, 46)
            if (head.u32(0) != 0x02014b50L) reject("central signature")
            val flags = head.u16(8)
            if (flags and 0x2041 != 0) reject("encrypted")
            if (head.u16(10) !in listOf(0,8)) reject("unsupported method")
            if (head.u16(34) != 0) reject("multi disk entry")
            if (head.u32(20) == 0xffffffffL || head.u32(24) == 0xffffffffL || head.u32(42) >= offset) reject("zip64 or local offset")
            val name = head.u16(28)
            if (name !in 1..4096) reject("name length")
            val record = 46L+name+head.u16(30)+head.u16(32)
            if (record > end-cursor) reject("central record length")
            cursor += record
        }
        if (cursor != end || file.size() != size) reject("central extent changed")
        if (cancelled()) reject("cancelled")
        Envelope(count, bytes)
    }

fun main() {
    val path = Files.createTempFile("zip-envelope-", ".zip")
    var checks = 0
    fun verify(ok: Boolean) { check(ok); checks++ }
    fun zip(n: Int, comment: String = ""): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { out ->
            out.setComment(comment)
            repeat(n) { i -> out.putNextEntry(ZipEntry("file$i.txt")); out.write(byteArrayOf(1,2,3)); out.closeEntry() }
        }
        return bytes.toByteArray()
    }
    fun inspectBytes(bytes: ByteArray): Envelope { Files.write(path,bytes); return inspect(path) }
    fun denies(bytes: ByteArray, reason: String) {
        try { inspectBytes(bytes); error("Expected rejection: $reason") }
        catch (e: IOException) { verify(e.message == reason) }
    }
    fun ByteArray.changed(i: Int, v: Int) = copyOf().also { it[i] = v.toByte() }
    try {
        for (n in listOf(0,1,2,127,512)) verify(inspectBytes(zip(n)).entries == n)
        verify(inspectBytes(zip(1,"x".repeat(65535))).entries == 1)
        denies(zip(513),"central bound")
        val valid = zip(1)
        val end = valid.size-22
        val central = valid.u32(end+16).toInt()
        denies(valid.copyOf(valid.size-1),"missing EOCD")
        denies(valid.changed(end+4,1),"multi disk")
        denies(valid.changed(end+8,0),"multi disk")
        denies(valid.changed(end+12,0),"central bound")
        denies(valid.changed(central,0),"central signature")
        denies(valid.changed(central+8,1),"encrypted")
        denies(valid.changed(central+10,99),"unsupported method")
        denies(valid.changed(central+34,1),"multi disk entry")
        denies(valid.changed(central+28,0),"name length")
        denies(valid.changed(central+30,255),"central record length")
        denies(valid.copyOf().also { for (i in 42..45) it[central+i] = 255.toByte() },"zip64 or local offset")
        // This probe intentionally does NOT prove local-header integrity or payload correctness.
        verify(inspectBytes(valid.changed(0,0)).entries == 1)
        Files.write(path,valid)
        try { inspect(path) { true }; error("Expected cancellation") } catch (e: IOException) { verify(e.message == "cancelled") }
        FileChannel.open(path, java.nio.file.StandardOpenOption.WRITE).use { it.position(MAX_ARCHIVE); it.write(ByteBuffer.wrap(byteArrayOf(0))) }
        try { inspect(path); error("Expected input cap") } catch (e: IOException) { verify(e.message == "archive size") }
        println("ZIP_ENVELOPE_PROBE $checks checks passed")
    } finally { Files.deleteIfExists(path) }
}
