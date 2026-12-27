package com.decopa.filerion.core

import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class PeerReadGrantTest {
    private val session = UUID.randomUUID()
    private val scope = PeerReadGrant.Scope(UUID.randomUUID(),3,"a".repeat(64))
    private val peer = ByteArray(32) { 7 }
    private var time = 100L
    private fun issue() = requireNotNull(PeerReadGrant.issue(session,scope,peer) { time })

    @Test fun tokenIsIssuedOnceAndRedeemedOnce() {
        issue().use { grant ->
            val token = requireNotNull(grant.takeToken())
            try {
                assertEquals(32,token.size)
                assertNull(grant.takeToken())
                assertTrue(grant.redeem(session,scope,peer,token))
                assertFalse(grant.redeem(session,scope,peer,token))
            } finally { token.fill(0) }
        }
    }

    @Test fun exactSessionSnapshotAndPeerAreRequired() {
        issue().use { grant ->
            val token = requireNotNull(grant.takeToken())
            try {
                assertFalse(grant.redeem(UUID.randomUUID(),scope,peer,token))
                assertFalse(grant.redeem(session,scope.copy(stageId=UUID.randomUUID()),peer,token))
                assertFalse(grant.redeem(session,scope.copy(bytes=4),peer,token))
                assertFalse(grant.redeem(session,scope.copy(sha256="b".repeat(64)),peer,token))
                assertFalse(grant.redeem(session,scope,ByteArray(32),token))
                assertFalse(grant.redeem(session,scope,peer,token))
            } finally { token.fill(0) }
        }
    }

    @Test fun denialDoesNotPreventLaterCorrectRedemptionBeforeBudget() {
        issue().use { grant ->
            val token = requireNotNull(grant.takeToken())
            val wrong = token.copyOf().apply { this[0] = (this[0].toInt() xor 1).toByte() }
            try {
                assertFalse(grant.redeem(session,scope,peer,wrong))
                assertFalse(grant.redeem(session,scope,peer,ByteArray(31)))
                assertTrue(grant.redeem(session,scope,peer,token))
            } finally { token.fill(0); wrong.fill(0) }
        }
    }

    @Test fun expirationAtExactBoundaryAndNoLifetimeExtension() {
        issue().use { grant ->
            val token = requireNotNull(grant.takeToken())
            try {
                time += PeerReadGrant.LIFETIME_NANOS-1
                assertFalse(grant.redeem(session,scope,peer,ByteArray(0)))
                time += 1
                assertFalse(grant.redeem(session,scope,peer,token))
                time = 100
                assertFalse(grant.redeem(session,scope,peer,token))
            } finally { token.fill(0) }
        }
        issue().use { grant ->
            time += PeerReadGrant.LIFETIME_NANOS
            assertNull(grant.takeToken())
        }
    }

    @Test fun backwardsClockAndExplicitStopFailClosed() {
        issue().use { grant ->
            time += 10
            val token = requireNotNull(grant.takeToken())
            try {
                time -= 1
                assertFalse(grant.redeem(session,scope,peer,token))
            } finally { token.fill(0) }
        }
        issue().use { grant ->
            val token = requireNotNull(grant.takeToken())
            try {
                grant.close()
                assertFalse(grant.redeem(session,scope,peer,token))
            } finally { token.fill(0) }
        }
        val grant = issue()
        grant.close()
        assertNull(grant.takeToken())
    }

    @Test fun invalidScopeAndPeerAreRejectedAndInputsAreNotRetainedByReference() {
        assertNull(PeerReadGrant.issue(session,scope.copy(bytes=-1),peer))
        assertNull(PeerReadGrant.issue(session,scope.copy(bytes=PeerReadGrant.MAX_BYTES+1),peer))
        assertNull(PeerReadGrant.issue(session,scope.copy(sha256="invalid"),peer))
        assertNull(PeerReadGrant.issue(session,scope,ByteArray(31)))
        val original = peer.copyOf()
        issue().use { grant ->
            val token = requireNotNull(grant.takeToken())
            try {
                peer.fill(0)
                assertTrue(grant.redeem(session,scope,original,token))
                assertArrayEquals(ByteArray(32) { 7 },original)
            } finally { token.fill(0); original.fill(0) }
        }
    }

    @Test fun simultaneousRedemptionsHaveExactlyOneWinner() {
        issue().use { grant ->
            val token = requireNotNull(grant.takeToken())
            val start = CountDownLatch(1)
            val done = CountDownLatch(8)
            val wins = AtomicInteger()
            try {
                repeat(8) {
                    Thread {
                        try {
                            if (start.await(5,TimeUnit.SECONDS) &&
                                grant.redeem(session,scope,peer,token)) wins.incrementAndGet()
                        } finally { done.countDown() }
                    }.apply { isDaemon=true; start() }
                }
                start.countDown()
                assertTrue(done.await(5,TimeUnit.SECONDS))
                assertEquals(1,wins.get())
            } finally { token.fill(0) }
        }
    }

    @Test fun separateGrantsRejectCrossReplayAndRedactDescriptions() {
        issue().use { first ->
            issue().use { second ->
                val a = requireNotNull(first.takeToken())
                val b = requireNotNull(second.takeToken())
                try {
                    assertFalse(a.contentEquals(b))
                    assertFalse(second.redeem(session,scope,peer,a))
                    assertTrue(first.redeem(session,scope,peer,a))
                    assertTrue(second.redeem(session,scope,peer,b))
                    assertEquals("PeerReadGrant(redacted)",first.toString())
                    assertEquals("PeerReadGrant.Scope(redacted)",scope.toString())
                } finally { a.fill(0); b.fill(0) }
            }
        }
    }
}
