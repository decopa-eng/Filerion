package com.decopa.filerion.core

import java.security.GeneralSecurityException
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class VaultRecoveryHandoffTest {
    private fun identity() = VaultRecoveryId(UUID.randomUUID(), 1, UUID.randomUUID())

    @Test fun codeIsLosslessAndStrict() {
        val raw = ByteArray(32) { (it * 9).toByte() }
        val code = VaultRecoveryCode.encode(raw)
        assertEquals(71, code.size)
        for (i in 8 until code.size step 9) assertEquals('-', code[i])
        val decoded = requireNotNull(VaultRecoveryCode.decode(code))
        try { assertArrayEquals(raw, decoded) } finally { decoded.fill(0) }
        val lower = CharArray(code.size) { code[it].lowercaseChar() }
        val fromLower = requireNotNull(VaultRecoveryCode.decode(lower))
        try { assertArrayEquals(raw, fromLower) } finally { fromLower.fill(0); lower.fill('\u0000') }
        assertNull(VaultRecoveryCode.decode(code.copyOf(70)))
        assertNull(VaultRecoveryCode.decode(code.copyOf().also { it[8] = ' ' }))
        assertNull(VaultRecoveryCode.decode(code.copyOf().also { it[0] = 'Ｇ' }))
        assertNull(VaultRecoveryCode.decode(code.copyOf().also { it[70] = 'Z' }))
        code.fill('\u0000')
        raw.fill(0)
    }

    @Test fun confirmationRequiresExactRecordAndCorrectReentry() {
        val expected = identity()
        val data = ByteArray(32) { 23 }
        VaultRecoveryHandoff.create(expected, data).use { session ->
            val record = session.encryptedRecord()
            val premature = CharArray(71) { 'A' }
            assertFalse(session.confirm(record, premature))
            assertTrue(premature.all { it == '\u0000' })
            assertEquals(VaultRecoveryHandoff.State.READY, session.state)
            val display = session.reveal()
            try {
                val wrong = display.copyOf().also { it[0] = if (it[0] == '0') '1' else '0' }
                assertFalse(session.confirm(record, wrong))
                assertTrue(wrong.all { it == '\u0000' })
                val badRecord = record.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
                val entry = display.copyOf()
                assertFalse(session.confirm(badRecord, entry))
                assertTrue(entry.all { it == '\u0000' })
                val reentered = display.copyOf()
                assertTrue(session.confirm(record, reentered))
                assertTrue(reentered.all { it == '\u0000' })
                assertEquals(VaultRecoveryHandoff.State.CONFIRMED, session.state)
                assertFalse(session.confirm(record, display.copyOf()))
                try { session.reveal(); fail("Repeated disclosure") }
                catch (e: GeneralSecurityException) { assertEquals("Vault recovery unavailable", e.message) }
            } finally { display.fill('\u0000'); data.fill(0) }
        }
        VaultRecoveryHandoff.create(expected, ByteArray(32)).use { session ->
            val record = session.encryptedRecord()
            val code = session.reveal()
            try {
                repeat(5) { assertFalse(session.confirm(record, CharArray(71))) }
                assertEquals(VaultRecoveryHandoff.State.CLOSED, session.state)
                assertFalse(session.confirm(record, code.copyOf()))
            } finally { code.fill('\u0000') }
        }
        val closed = VaultRecoveryHandoff.create(expected, ByteArray(32))
        closed.close()
        try { closed.reveal(); fail("Disclosure after close") }
        catch (e: GeneralSecurityException) { assertEquals("Vault recovery unavailable", e.message) }
    }
}
