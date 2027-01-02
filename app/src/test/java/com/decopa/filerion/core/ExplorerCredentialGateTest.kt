package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class ExplorerCredentialGateTest {
    @Test fun lockRequiresMatchingFreshCredentialResultAndSuccessfulPersistence() {
        var now = 1L
        var stored = false
        val gate = ExplorerCredentialGate(stored) { now }
        fun persist(value: Boolean): Boolean { stored = value; return true }
        assertFalse(gate.locked)
        assertFalse(gate.begin(1))
        assertTrue(gate.lock(::persist))
        assertTrue(stored)
        assertTrue(gate.locked)
        assertTrue(gate.begin(2))
        assertFalse(gate.begin(3))
        assertFalse(gate.complete(3,true,::persist))
        assertTrue(gate.awaiting)
        assertFalse(gate.complete(2,false,::persist))
        assertTrue(gate.locked)
        assertFalse(gate.complete(2,true,::persist))
        assertTrue(gate.begin(4))
        now += ExplorerCredentialGate.REQUEST_MS
        assertFalse(gate.complete(4,true,::persist))
        assertTrue(gate.begin(5))
        assertFalse(gate.complete(5,true) { false })
        assertTrue(gate.locked)
        assertTrue(stored)
        assertTrue(gate.begin(6))
        assertTrue(gate.complete(6,true,::persist))
        assertFalse(gate.locked)
        assertFalse(stored)
        assertFalse(gate.complete(6,true,::persist))
    }

    @Test fun recreationAndAbandonedOrFailedLockDoNotRestoreCredentialAuthority() {
        var now = 10L
        val gate = ExplorerCredentialGate(false) { now }
        assertFalse(gate.lock { false })
        assertTrue(gate.locked)
        assertTrue(gate.begin(7))
        gate.abandon()
        assertFalse(gate.complete(7,true) { error("Abandoned result") })
        val reopened = ExplorerCredentialGate(true) { now }
        assertFalse(reopened.complete(7,true) { error("Recreated authority") })
        assertTrue(reopened.begin(8))
        now--
        assertFalse(reopened.complete(8,true) { error("Clock regressed") })
        assertTrue(reopened.locked)
        assertTrue(reopened.begin(9))
        assertTrue(reopened.lock { true })
        assertFalse(reopened.complete(9,true) { error("Relocked") })
    }
}
