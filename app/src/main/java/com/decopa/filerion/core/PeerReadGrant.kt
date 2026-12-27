package com.decopa.filerion.core

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/**
 * Unwired one-shot authorization for reading exactly one approved private snapshot.
 * This is NOT peer authentication, proof of current content, or a network listener.
 * A trusted future adapter must obtain the peer fingerprint from the authenticated
 * channel, confirm the session/network is current, revalidate the approved snapshot,
 * enforce read-only streaming, and stop in-flight work on revocation. No token may
 * be logged, persisted, put in a URL, or sent over an unverified channel.
 */
internal class PeerReadGrant private constructor(
    private val sessionId: UUID,
    private val scope: Scope,
    private val peer: ByteArray,
    private val approvedSource: PrivateCopyStager,
    private var pendingToken: ByteArray?,
    private val tokenHash: ByteArray,
    private val nowNanos: () -> Long,
    private val issuedAt: Long
) : AutoCloseable {
    companion object {
        const val MAX_BYTES = 32L * 1024 * 1024
        const val LIFETIME_NANOS = 120_000_000_000L
        private const val MAX_FAILURES = 5
        private const val SECRET_BYTES = 32
        private val HEX_DIGEST = Regex("[0-9a-f]{64}")

        fun issue(sessionId: UUID, scope: Scope, verifiedPeerFingerprint: ByteArray,
                  approvedSource: PrivateCopyStager,
                  nowNanos: () -> Long = System::nanoTime): PeerReadGrant? {
            if (scope.bytes !in 0..MAX_BYTES || !HEX_DIGEST.matches(scope.sha256) ||
                verifiedPeerFingerprint.size != SECRET_BYTES) return null
            val issuedAt = try { nowNanos() } catch (_: Exception) { return null }
            val token = ByteArray(SECRET_BYTES)
            try {
                SecureRandom().nextBytes(token)
                return PeerReadGrant(sessionId, scope, verifiedPeerFingerprint.copyOf(), approvedSource,
                    token, digest(token), nowNanos, issuedAt)
            } catch (e: Exception) {
                token.fill(0)
                throw e
            }
        }

        private fun digest(bytes: ByteArray): ByteArray =
            MessageDigest.getInstance("SHA-256").digest(bytes)
    }

    /** Exact operation identity plus expected content. The adapter must revalidate it. */
    internal data class Scope(val stageId: UUID, val bytes: Long, val sha256: String) {
        override fun toString(): String = "PeerReadGrant.Scope(redacted)"
    }

    private var closed = false
    private var revoked = false
    private var activeLease: ReadLease? = null
    private var transferClaimed = false
    private var failures = 0
    private var lastElapsed = 0L
    private var samplingClock = false

    // All mutable state and redemption are synchronized. The monotonic difference
    // remains meaningful across nanoTime's signed wrap for this short lifetime.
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
        if (elapsed < lastElapsed || elapsed >= LIFETIME_NANOS) {
            close()
            return false
        }
        lastElapsed = elapsed
        return true
    }

    /** Transfer ownership once; the caller must clear the returned buffer. */
    @Synchronized fun takeToken(): ByteArray? {
        if (!live()) return null
        val token = pendingToken ?: return null
        pendingToken = null
        return token
    }

    /** A lease is valid only while this grant remains live. The trusted adapter
     * must poll before/after I/O and independently close blocked sockets on stop.
     * Closing the lease is terminal; no replay or renewal is allowed.
     */
    internal inner class ReadLease internal constructor() : AutoCloseable {
        fun isActive(): Boolean = synchronized(this@PeerReadGrant) {
            activeLease === this && live()
        }
        /** Reject a different private workspace before disclosing an offer. */
        internal fun authorizesSource(source: PrivateCopyStager): Boolean = synchronized(this@PeerReadGrant) {
            if (activeLease !== this || !live()) false
            else if (source !== approvedSource) { this@PeerReadGrant.close(); false }
            else true
        }
        /** Exactly one transfer may claim this lease, for the original approved scope and source. */
        internal fun claim(requested: Scope, source: PrivateCopyStager): Boolean = synchronized(this@PeerReadGrant) {
            if (!authorizesSource(source) || transferClaimed || requested != scope) false
            else { transferClaimed = true; true }
        }
        /** Terminal success is distinct from owner revocation. */
        internal fun finish(): Boolean = synchronized(this@PeerReadGrant) {
            if (activeLease !== this || !transferClaimed || !live()) false
            else { this@PeerReadGrant.release(); true }
        }
        internal fun release() {
            synchronized(this@PeerReadGrant) {
                if (activeLease === this) this@PeerReadGrant.release()
            }
        }
        override fun close() {
            synchronized(this@PeerReadGrant) {
                if (activeLease === this) this@PeerReadGrant.close()
            }
        }
        override fun toString(): String = "PeerReadGrant.ReadLease(redacted)"
    }

    /** One successful redemption only, for the exact read scope and peer.
     * Caller supplies authenticated channel identity, not an untrusted request field.
     * Input buffers remain caller-owned. A denial never extends the lifetime.
     */
    @Synchronized fun redeem(requestSessionId: UUID, requested: Scope,
                             channelFingerprint: ByteArray, presentedToken: ByteArray): ReadLease? {
        if (!live() || pendingToken != null || activeLease != null) return null
        val peerMatches = channelFingerprint.size == SECRET_BYTES &&
            MessageDigest.isEqual(peer, channelFingerprint)
        val tokenMatches = if (presentedToken.size != SECRET_BYTES) false else {
            val candidate = digest(presentedToken)
            try { MessageDigest.isEqual(tokenHash, candidate) }
            finally { candidate.fill(0) }
        }
        if (requestSessionId != sessionId || requested != scope || !peerMatches || !tokenMatches) {
            if (++failures >= MAX_FAILURES) close()
            return null
        }
        clearSecrets()
        return ReadLease().also { activeLease = it }
    }

    private fun clearSecrets() {
        pendingToken?.fill(0)
        pendingToken = null
        tokenHash.fill(0)
        peer.fill(0)
    }

    /** Poll from transport watchdog, including before token redemption.
     * Ordinary exchange cleanup does not masquerade as user cancellation.
     */
    @Synchronized internal fun transportCancelled(): Boolean = if (closed) revoked else !live()

    @Synchronized internal fun release() {
        closed = true
        activeLease = null
        clearSecrets()
    }

    /** Call on user stop, backgrounding, permission/network/session change. */
    @Synchronized override fun close() {
        if (!closed) revoked = true
        release()
    }

    override fun toString(): String = "PeerReadGrant(redacted)"
}
