package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class ForegroundDisclosureTest {
    @Test fun expiryRevocationAndReplacementNeverRestoreOldDisplayAuthority() {
        var now = 100L
        val gate = ForegroundDisclosure { now }
        assertFalse(gate.permits(null))
        val first = gate.issue()
        now += ForegroundDisclosure.WINDOW_MS-1
        assertTrue(gate.permits(first))
        now++
        assertFalse(gate.permits(first))
        now = 100L
        assertFalse(gate.permits(first))
        val second = gate.issue()
        assertFalse(gate.permits(first))
        assertTrue(gate.permits(second))
        val third = gate.issue()
        assertFalse(gate.permits(second))
        assertTrue(gate.permits(third))
        gate.revoke()
        assertFalse(gate.permits(third))
        val fourth = gate.issue()
        now--
        assertFalse(gate.permits(fourth))
        now++
        assertFalse(gate.permits(fourth))
    }
}
