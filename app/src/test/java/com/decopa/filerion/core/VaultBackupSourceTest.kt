package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class VaultBackupSourceTest {
    @Test fun failedObjectReadCloseOrCancellationCannotBecomeSuccessfulEofOrReopen() {
        val vault = UUID.randomUUID()
        val bytes = byteArrayOf(1,2,3)
        fun entry(): VaultStoredObject = VaultStoredObject(
            VaultObjectContext(vault,1,UUID.randomUUID(),1,1),
            StagedCopyEvidence(bytes.size.toLong(),MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it.toInt() and 255) }))
        val entries = listOf(entry(),entry())
        fun denied(action: () -> Unit) {
            try { action(); fail("Failed backup source accepted") } catch (_: IOException) {}
        }
        for (mode in listOf("read","close","hash","cancel")) {
            var opens = 0
            var closes = 0
            var stopped = false
            val source = VaultBackup.Source(byteArrayOf(9),entries,{
                opens++
                object : ByteArrayInputStream(if (mode == "hash") byteArrayOf(4,5,6) else bytes) {
                    override fun read(b: ByteArray,off: Int,len: Int): Int {
                        if (mode == "read") throw IOException("Read failure")
                        return super.read(b,off,len)
                    }
                    override fun close() {
                        closes++
                        if (mode == "close") throw IOException("Close failure")
                        if (mode == "cancel") stopped = true
                        super.close()
                    }
                }
            },{ stopped })
            source.use {
                assertEquals(9,it.read())
                if (mode != "read") assertEquals(3,it.read(ByteArray(3)))
                denied { it.read() }
                stopped = false
                denied { it.read() }
                denied { it.read(ByteArray(3)) }
                assertEquals(1,opens)
                assertEquals(1,closes)
            }
            assertEquals(1,closes)
        }
        var opens = 0
        VaultBackup.Source(byteArrayOf(9),entries,{ opens++; ByteArrayInputStream(bytes) },{ false }).use {
            assertArrayEquals(byteArrayOf(9)+bytes+bytes,it.readBytes())
            assertEquals(-1,it.read())
            assertEquals(2,opens)
        }
    }
}
