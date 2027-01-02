package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class SelectedMediaTest {
    @Test fun exactSelectionBoundedObservationAndRevocation() {
        val p = SelectedMedia
        assertEquals(listOf("a","b"),p.resolve(null,2,{ listOf("a","b")[it] }) { true })
        assertEquals(listOf("a"),p.resolve("a",1,{ "a" }) { true })
        assertNull(p.resolve("a",2,{ listOf("a","b")[it] }) { true })
        assertNull(p.resolve(null,2,{ "a" }) { true })
        assertNull(p.resolve<String>(null,9,{ error("Oversize inspected") }) { true })
        assertNull(p.resolve("a",null,{ error("No clip") }) { false })
        val rows = listOf("a","b")
        val opened = ArrayList<String>()
        val result = p.inspect(rows,{ true },{ "image/png" },{ row,_ ->
            opened.add(row)
            ByteArrayInputStream(row.toByteArray())
        },{ false })
        assertEquals(rows,opened)
        assertEquals(2,result.size)
        assertEquals(1L,result[0].evidence.bytes)
        assertNotEquals(result[0].evidence.sha256,result[1].evidence.sha256)
        try {
            p.inspect(rows,{ it != "b" },{ "image/png" },{ _,_ -> error("Denied scope opened") },{ false })
            fail("Denied scope")
        } catch (_: SecurityException) {}
        var allowed = true
        try {
            p.inspect(rows,{ allowed },{ "video/mp4" },{ _,_ ->
                object : ByteArrayInputStream(byteArrayOf(1)) {
                    override fun close() { allowed = false }
                }
            },{ false })
            fail("Late denial")
        } catch (_: SecurityException) {}
        try {
            p.inspect(rows,{ true },{ "text/plain" },{ _,_ -> error("Nonmedia opened") },{ false })
            fail("Wrong type")
        } catch (_: IOException) {}
        var mimeReads = 0
        try {
            p.inspect(rows,{ true },{ if (++mimeReads == 1) "image/png" else "image/jpeg" },
                { _,_ -> ByteArrayInputStream(byteArrayOf(1)) },{ false })
            fail("Changed representation")
        } catch (_: IOException) {}
    }
}
