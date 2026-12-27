package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

/**
 * One explicit receiver approval for a single incoming private snapshot.
 * Only a trusted foreground controller may create this after displaying and
 * approving the immutable manifest and independently authenticating the peer.
 * The caller must supply the actual authenticated channel identity, not an
 * identity from the request payload. Approval binds one exact private workspace
 * instance before any source is opened. No network, persistence or publication.
 */
internal class PeerReceiveConsent private constructor(
    private val sessionId: UUID,
    private val scope: PeerReadGrant.Scope,
    private val peer: ByteArray,
    private val approvedTarget: PrivateCopyStager,
    private val nowNanos: () -> Long,
    private val issuedAt: Long
) : AutoCloseable {
    companion object {
        fun approve(sessionId: UUID, scope: PeerReadGrant.Scope,
                    verifiedPeerFingerprint: ByteArray, approvedTarget: PrivateCopyStager,
                    nowNanos: () -> Long = System::nanoTime): PeerReceiveConsent? {
            if (scope.bytes !in 0..PeerReadGrant.MAX_BYTES ||
                !scope.sha256.matches(Regex("[0-9a-f]{64}")) ||
                verifiedPeerFingerprint.size != 32) return null
            val issuedAt = try { nowNanos() } catch (_: Exception) { return null }
            return PeerReceiveConsent(sessionId, scope, verifiedPeerFingerprint.copyOf(), approvedTarget,
                nowNanos, issuedAt)
        }
    }

    private val operationId = UUID.randomUUID()
    private var closed = false
    private var revoked = false
    private var claimed = false
    private var lastElapsed = 0L
    private var samplingClock = false

    private fun live(): Boolean {
        if (closed) return false
        // Trusted clock must be nonblocking and non-reentrant. A callback that
        // reenters authority or closes it must never make the outer check pass.
        if (samplingClock) {
            close()
            return false
        }
        samplingClock = true
        val elapsed = try { nowNanos() - issuedAt } catch (_: Exception) {
            close()
            return false
        } finally { samplingClock = false }
        if (closed) return false
        if (elapsed < lastElapsed || elapsed >= PeerReadGrant.LIFETIME_NANOS) {
            close()
            return false
        }
        lastElapsed = elapsed
        return true
    }

    @Synchronized private fun claim(requestSession: UUID, requested: PeerReadGrant.Scope,
                                    channelFingerprint: ByteArray, target: PrivateCopyStager): Boolean {
        if (!live() || claimed) return false
        if (target !== approvedTarget || requestSession != sessionId || requested != scope ||
            channelFingerprint.size != 32 || !MessageDigest.isEqual(peer,channelFingerprint)) {
            // A mismatched attempt requires fresh explicit consent.
            close()
            return false
        }
        claimed = true
        peer.fill(0)
        return true
    }

    /** For the trusted claimed exchange's control and body I/O only. */
    @Synchronized internal fun isActive(): Boolean = claimed && live()

    @Synchronized private fun stopped(): Boolean = !live()

    /**
     * A claim consumes the approval even on a failure. Never retry automatically.
     * The receiver allocates its own operation ID; the remote UUID is only
     * manifest identity, not a local path or checkpoint authority.
     * Transport must complete its authenticated framing and close before the
     * source callback returns; independently interrupt blocked I/O on revocation.
     */
    fun receive(requestSession: UUID, requested: PeerReadGrant.Scope,
                channelFingerprint: ByteArray, stager: PrivateCopyStager,
                cancelled: () -> Boolean = { false },
                progress: (TransferProgress) -> Unit = {},
                withSource: ((() -> InputStream, () -> Boolean) -> Unit) -> Unit): PrivateStageReceipt =
        receiveAndConfirm(requestSession,requested,channelFingerprint,stager,cancelled,progress,{},withSource)

    /** Confirmation is after private verification but within the original approval.
     * A failed acknowledgement never rolls back the verified local snapshot.
     */
    internal fun receiveAndConfirm(requestSession: UUID, requested: PeerReadGrant.Scope,
                channelFingerprint: ByteArray, stager: PrivateCopyStager,
                cancelled: () -> Boolean = { false },
                progress: (TransferProgress) -> Unit = {},
                confirm: () -> Unit,
                withSource: ((() -> InputStream, () -> Boolean) -> Unit) -> Unit): PrivateStageReceipt {
        if (!claim(requestSession,requested,channelFingerprint,stager))
            throw IOException("Peer receive not authorized")
        try {
            val receipt = approvedTarget.stagePeerSnapshot(operationId,
                StagedCopyEvidence(scope.bytes,scope.sha256),
                { stopped() || cancelled() },progress,withSource)
            if (stopped() || cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            confirm()
            if (cancelled() || Thread.currentThread().isInterrupted || !finish()) throw StagedCopy.Cancelled()
            return receipt
        } finally {
            release()
        }
    }

    @Synchronized private fun finish(): Boolean {
        if (!claimed || !live()) return false
        release()
        return true
    }

    /** Includes pre-claim expiry; normal terminal cleanup is not cancellation. */
    @Synchronized internal fun transportCancelled(): Boolean = if (closed) revoked else !live()

    @Synchronized internal fun release() {
        closed = true
        peer.fill(0)
    }

    /** Revocation is cooperative; transport owner also stops active I/O. */
    @Synchronized override fun close() {
        if (!closed) revoked = true
        release()
    }

    override fun toString(): String = "PeerReceiveConsent(redacted)"
}
