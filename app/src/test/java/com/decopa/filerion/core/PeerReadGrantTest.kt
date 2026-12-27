package com.decopa.filerion.core

import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class PeerReadGrantTest {
    @get:Rule val temp = TemporaryFolder()
    private val source by lazy { PrivateCopyStager(temp.newFolder().toPath()) }
    private val session = UUID.randomUUID()
    private val scope = PeerReadGrant.Scope(UUID.randomUUID(),3,"a".repeat(64))
    private val peer = ByteArray(32) { 7 }
    private var time = 100L
    private fun issue() = requireNotNull(PeerReadGrant.issue(session,scope,peer,source) { time })

    @Test fun tokenIsIssuedOnceAndRedeemedOnce() {
        issue().use { grant ->
            val token = requireNotNull(grant.takeToken())
            try {
                assertEquals(32,token.size)
                assertNull(grant.takeToken())
                assertNotNull(grant.redeem(session,scope,peer,token))
                assertNull(grant.redeem(session,scope,peer,token))
            } finally { token.fill(0) }
        }
    }

    @Test fun exactSessionSnapshotAndPeerAreRequired() {
        issue().use { grant ->
            val token = requireNotNull(grant.takeToken())
            try {
                assertNull(grant.redeem(UUID.randomUUID(),scope,peer,token))
                assertNull(grant.redeem(session,scope.copy(stageId=UUID.randomUUID()),peer,token))
                assertNull(grant.redeem(session,scope.copy(bytes=4),peer,token))
                assertNull(grant.redeem(session,scope.copy(sha256="b".repeat(64)),peer,token))
                assertNull(grant.redeem(session,scope,ByteArray(32),token))
                assertNull(grant.redeem(session,scope,peer,token))
            } finally { token.fill(0) }
        }
    }

    @Test fun denialDoesNotPreventLaterCorrectRedemptionBeforeBudget() {
        issue().use { grant ->
            val token = requireNotNull(grant.takeToken())
            val wrong = token.copyOf().apply { this[0] = (this[0].toInt() xor 1).toByte() }
            try {
                assertNull(grant.redeem(session,scope,peer,wrong))
                assertNull(grant.redeem(session,scope,peer,ByteArray(31)))
                assertNotNull(grant.redeem(session,scope,peer,token))
            } finally { token.fill(0); wrong.fill(0) }
        }
    }

    @Test fun expirationAtExactBoundaryAndNoLifetimeExtension() {
        issue().use { grant ->
            val token = requireNotNull(grant.takeToken())
            try {
                time += PeerReadGrant.LIFETIME_NANOS-1
                assertNull(grant.redeem(session,scope,peer,ByteArray(0)))
                time += 1
                assertNull(grant.redeem(session,scope,peer,token))
                time = 100
                assertNull(grant.redeem(session,scope,peer,token))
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
                assertNull(grant.redeem(session,scope,peer,token))
            } finally { token.fill(0) }
        }
        issue().use { grant ->
            val token = requireNotNull(grant.takeToken())
            try {
                grant.close()
                assertNull(grant.redeem(session,scope,peer,token))
            } finally { token.fill(0) }
        }
        val grant = issue()
        grant.close()
        assertNull(grant.takeToken())
    }

    @Test fun invalidScopeAndPeerAreRejectedAndInputsAreNotRetainedByReference() {
        assertNull(PeerReadGrant.issue(session,scope.copy(bytes=-1),peer,source))
        assertNull(PeerReadGrant.issue(session,scope.copy(bytes=PeerReadGrant.MAX_BYTES+1),peer,source))
        assertNull(PeerReadGrant.issue(session,scope.copy(sha256="invalid"),peer,source))
        assertNull(PeerReadGrant.issue(session,scope,ByteArray(31),source))
        val original = peer.copyOf()
        issue().use { grant ->
            val token = requireNotNull(grant.takeToken())
            try {
                peer.fill(0)
                assertNotNull(grant.redeem(session,scope,original,token))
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
                                grant.redeem(session,scope,peer,token) != null) wins.incrementAndGet()
                        } finally { done.countDown() }
                    }.apply { isDaemon=true; start() }
                }
                start.countDown()
                assertTrue(done.await(5,TimeUnit.SECONDS))
                assertEquals(1,wins.get())
            } finally { token.fill(0) }
        }
    }

    @Test fun redeemedLeaseExpiresAtOriginalDeadlineWithoutRenewal() {
        issue().use { grant ->
            val token = requireNotNull(grant.takeToken())
            try {
                time += PeerReadGrant.LIFETIME_NANOS - 1
                val lease = requireNotNull(grant.redeem(session,scope,peer,token))
                assertTrue(lease.isActive())
                time++
                assertFalse(lease.isActive())
                time = 100L
                assertFalse(lease.isActive())
                assertNull(grant.redeem(session,scope,peer,token))
            } finally { token.fill(0) }
        }
    }

    @Test fun userStopRevokesAlreadyRedeemedLease() {
        issue().use { grant ->
            val token = requireNotNull(grant.takeToken())
            try {
                val lease = requireNotNull(grant.redeem(session,scope,peer,token))
                assertTrue(lease.isActive())
                grant.close()
                assertFalse(lease.isActive())
                assertNull(grant.takeToken())
                assertNull(grant.redeem(session,scope,peer,token))
            } finally { token.fill(0) }
        }
    }

    @Test fun replayDoesNotCancelOrExtendActiveLeaseAndCloseIsTerminal() {
        issue().use { grant ->
            val token = requireNotNull(grant.takeToken())
            try {
                val lease = requireNotNull(grant.redeem(session,scope,peer,token))
                repeat(8) { assertNull(grant.redeem(session,scope,peer,token)) }
                assertTrue(lease.isActive())
                assertEquals("PeerReadGrant.ReadLease(redacted)",lease.toString())
                lease.close()
                lease.close()
                assertFalse(lease.isActive())
                assertNull(grant.redeem(session,scope,peer,token))
            } finally { token.fill(0) }
        }
    }

    @Test fun clockFailureDuringActiveLeaseRevokesPermanently() {
        var broken = false
        val grant = requireNotNull(PeerReadGrant.issue(session,scope,peer,source) {
            if (broken) error("clock failed")
            time
        })
        grant.use {
            val token = requireNotNull(grant.takeToken())
            try {
                val lease = requireNotNull(grant.redeem(session,scope,peer,token))
                assertTrue(lease.isActive())
                broken = true
                assertFalse(lease.isActive())
                broken = false
                assertFalse(lease.isActive())
            } finally { token.fill(0) }
        }
    }

    @Test fun issuanceClockFailureAndReentrantSamplingFailClosed() {
        assertNull(PeerReadGrant.issue(session,scope,peer,source) { error("fixture clock") })
        lateinit var grant: PeerReadGrant
        var reenter = false
        grant = requireNotNull(PeerReadGrant.issue(session,scope,peer,source) {
            if (reenter) assertNull(grant.takeToken())
            time
        })
        grant.use {
            reenter = true
            assertNull(grant.takeToken())
            reenter = false
            assertTrue(grant.transportCancelled())
            assertNull(grant.takeToken())
        }
    }

    @Test fun closeDuringRedemptionClockSampleCannotMintLeaseWithClearedSecrets() {
        lateinit var grant: PeerReadGrant
        var revoke = false
        grant = requireNotNull(PeerReadGrant.issue(session,scope,peer,source) {
            if (revoke) grant.close()
            time
        })
        grant.use {
            val token = requireNotNull(grant.takeToken())
            try {
                revoke = true
                assertNull(grant.redeem(session,scope,peer,token))
                assertTrue(grant.transportCancelled())
                revoke = false
                assertNull(grant.redeem(session,scope,peer,token))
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
                    assertNull(second.redeem(session,scope,peer,a))
                    assertNotNull(first.redeem(session,scope,peer,a))
                    assertNotNull(second.redeem(session,scope,peer,b))
                    assertEquals("PeerReadGrant(redacted)",first.toString())
                    assertEquals("PeerReadGrant.Scope(redacted)",scope.toString())
                } finally { a.fill(0); b.fill(0) }
            }
        }
    }
}
