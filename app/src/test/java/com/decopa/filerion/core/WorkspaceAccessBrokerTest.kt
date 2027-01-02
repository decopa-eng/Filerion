package com.decopa.filerion.core

import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class WorkspaceAccessBrokerTest {
    private val a = UUID.randomUUID()
    private val b = UUID.randomUUID()
    private val read = WorkspaceAccessBroker.Scope("provider","root","document","raw",null,
        WorkspaceAccessBroker.Operation.READ)
    private val share = read.copy(operation=WorkspaceAccessBroker.Operation.SHARE)
    private val allow = { true }

    @Test fun profileSwitchAndLockDoNotRestoreGrantsOrAcceptStaleAuthentication() {
        val broker = WorkspaceAccessBroker(setOf(a,b)) { 100L }
        assertTrue(broker.activate(a))
        val oldChallenge = requireNotNull(broker.beginAuthentication())
        val challenge = requireNotNull(broker.beginAuthentication())
        assertNull(broker.completeAuthentication(oldChallenge,true))
        val session = requireNotNull(broker.completeAuthentication(challenge,true))
        assertNull(broker.completeAuthentication(challenge,true))
        val grant = requireNotNull(broker.admit(session,read,allow))
        assertEquals(WorkspaceAccessBroker.Decision.ALLOWED,broker.check(grant,a,read,allow))
        assertEquals(WorkspaceAccessBroker.Decision.WRONG_SCOPE,broker.check(grant,b,read) {
            error("Cross-profile observation")
        })
        assertEquals(WorkspaceAccessBroker.Decision.WRONG_SCOPE,broker.check(grant,a,share) {
            error("Read must not confer share")
        })
        assertTrue(broker.activate(b))
        assertNull(broker.admit(session,read,allow))
        val other = requireNotNull(broker.completeAuthentication(requireNotNull(broker.beginAuthentication()),true))
        val otherGrant = requireNotNull(broker.admit(other,read,allow))
        assertEquals(WorkspaceAccessBroker.Decision.WRONG_SCOPE,broker.check(grant,a,read,allow))
        assertTrue(broker.activate(a))
        assertEquals(WorkspaceAccessBroker.Decision.LOCKED,broker.check(grant,a,read,allow))
        assertEquals(WorkspaceAccessBroker.Decision.WRONG_SCOPE,broker.check(otherGrant,b,read,allow))
        assertNull(broker.completeAuthentication(oldChallenge,true))
        assertFalse(broker.activate(UUID.randomUUID()))
        assertNull(broker.beginAuthentication())
    }

    @Test fun expiryDenialAndReentrantRevocationNeverConferCachedAuthority() {
        var now = 0L
        val broker = WorkspaceAccessBroker(setOf(a,b)) { now }
        assertTrue(broker.activate(a))
        val expiredChallenge = requireNotNull(broker.beginAuthentication())
        now += WorkspaceAccessBroker.CHALLENGE_MS
        assertNull(broker.completeAuthentication(expiredChallenge,true))
        val deniedChallenge = requireNotNull(broker.beginAuthentication())
        assertNull(broker.completeAuthentication(deniedChallenge,false))
        val session = requireNotNull(broker.completeAuthentication(requireNotNull(broker.beginAuthentication()),true))
        val grant = requireNotNull(broker.admit(session,read,allow))
        assertEquals(WorkspaceAccessBroker.Decision.DENIED,broker.check(grant,a,read) { false })
        assertEquals(WorkspaceAccessBroker.Decision.STALE,broker.check(grant,a,read,allow))
        val fresh = requireNotNull(broker.admit(session,read,allow))
        assertEquals(WorkspaceAccessBroker.Decision.STALE,broker.check(fresh,a,read) {
            broker.revoke(read); true
        })
        val another = requireNotNull(broker.admit(session,read,allow))
        now += WorkspaceAccessBroker.SESSION_MS-1
        assertEquals(WorkspaceAccessBroker.Decision.ALLOWED,broker.check(another,a,read,allow))
        now++
        assertEquals(WorkspaceAccessBroker.Decision.EXPIRED,broker.check(another,a,read) {
            error("Expired token reached provider")
        })
        now--
        assertEquals(WorkspaceAccessBroker.Decision.LOCKED,broker.check(another,a,read,allow))
        assertNull(broker.admit(session,read,allow))
        val again = requireNotNull(broker.completeAuthentication(requireNotNull(broker.beginAuthentication()),true))
        assertNull(broker.admit(again,read) { broker.revoke(read); true })
        assertNull(broker.admit(again,read) { broker.lock(); true })
    }

    @Test fun exactVersionRepresentationAndGrantCapacityStayBounded() {
        val broker = WorkspaceAccessBroker(setOf(a)) { 42L }
        assertTrue(broker.activate(a))
        val session = requireNotNull(broker.completeAuthentication(requireNotNull(broker.beginAuthentication()),true))
        val derivative = read.copy(version="qualified-v1",operation=WorkspaceAccessBroker.Operation.DERIVE)
        val grant = requireNotNull(broker.admit(session,derivative,allow))
        for (scope in listOf(derivative.copy(version="qualified-v2"),derivative.copy(root="other"),
            derivative.copy(representation="typed"),derivative.copy(document="another"))) {
            assertEquals(WorkspaceAccessBroker.Decision.WRONG_SCOPE,broker.check(grant,a,scope) {
                error("Scope widened")
            })
        }
        try { read.copy(operation=WorkspaceAccessBroker.Operation.DERIVE); fail("Missing version") }
        catch (_: IllegalArgumentException) {}
        repeat(WorkspaceAccessBroker.MAX_GRANTS-1) { i ->
            assertNotNull(broker.admit(session,read.copy(document="item-$i"),allow))
        }
        assertNull(broker.admit(session,share,allow))
        broker.revoke(derivative)
        assertNotNull(broker.admit(session,share,allow))
        assertEquals(WorkspaceAccessBroker.Decision.STALE,broker.check(grant,a,derivative,allow))
        broker.lock()
        assertNull(broker.admit(session,read,allow))
    }
}
