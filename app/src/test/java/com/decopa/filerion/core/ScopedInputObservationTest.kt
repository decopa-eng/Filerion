package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class ScopedInputObservationTest {
    @Test fun observedRevocationIsStickyAndOwnedStreamsCannotEscape() {
        var granted = true
        var opened = 0
        var closed = 0
        fun check() { if (!granted) throw SecurityException("Denied") }
        fun source(revokeDuringRead: Boolean = false): InputStream {
            opened++
            return object : ByteArrayInputStream(byteArrayOf(1,2,3)) {
                override fun read(b: ByteArray,off: Int,len: Int): Int {
                    return super.read(b,off,len).also { if (revokeDuringRead) granted = false }
                }
                override fun close() { closed++ }
            }
        }
        val observed = ScopedInputObservation.consume(::check,{ source() }) { open ->
            open().use { it.readBytes().toList() }
        }
        assertEquals(listOf<Byte>(1,2,3),observed)
        assertEquals(1,closed)
        granted = false
        try {
            ScopedInputObservation.consume(::check,{ source() }) { it().use { s -> s.read() } }
            fail("Denied source opened")
        } catch (_: SecurityException) {}
        assertEquals(1,opened)
        granted = true
        try {
            ScopedInputObservation.consume(::check,{ source(true) }) { open ->
                open().use {
                    try { it.read(ByteArray(2)); fail("Revoked bytes returned") }
                    catch (_: SecurityException) { granted = true }
                }
                // A swallowed exception and restored grant cannot publish.
                "not accepted"
            }
            fail("Sticky denial was lost")
        } catch (_: IOException) {}
        assertEquals(2,closed)
        var retained: (() -> InputStream)? = null
        ScopedInputObservation.consume(::check,{ source() }) { open ->
            retained = open
            open().use { assertEquals(1,it.read()) }
        }
        try { requireNotNull(retained).invoke(); fail("Factory escaped") }
        catch (_: IOException) {}
        assertEquals(3,opened)
        assertEquals(3,closed)
        try {
            ScopedInputObservation.consume(::check,{ source() }) { open -> open() }
            fail("Stream escaped")
        } catch (_: IOException) {}
        assertEquals(4,closed)
        // A later independent observation still succeeds.
        assertEquals(1,ScopedInputObservation.consume(::check,{ source() }) { open ->
            open().use { it.read() }
        })
        assertEquals(5,closed)
    }
}
