package com.decopa.filerion.core

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/**
 * Foreground controller boundary for one explicitly approved private transfer.
 * The owner obtains the manifest and confirms the exact peer independently;
 * this class does not discover peers, publish files or activate a listener.
 * The trusted socket callback must use only the supplied fresh TLS context,
 * have bounded connect/accept and return a dedicated socket. It owns sockets
 * until successful return. Revocation during connect is checked on return;
 * active TLS I/O is interrupted by the carrier watchdog.
 */
internal class PeerTransferSession private constructor(
    private val binding: PeerTrustStore.Binding,
    private val context: SSLContext,
    private val authority: AutoCloseable,
    private val exchange: (SSLSocket, () -> Boolean) -> PrivateStageReceipt?
) : AutoCloseable {
    private val started = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)

    companion object {
        private fun bind(store: PeerTrustStore, approvedPeer: ByteArray): PeerTrustStore.Binding {
            if (approvedPeer.size != 32) throw IOException("Invalid approved peer")
            val binding = store.bind() ?: throw IOException("Peer trust unavailable")
            if (!MessageDigest.isEqual(binding.record.fingerprint(),approvedPeer)) {
                binding.close()
                throw IOException("Peer approval mismatch")
            }
            return binding
        }

        /** Caller has approved this exact receipt and peer. No network access here. */
        fun prepareSend(store: PeerTrustStore, identity: PeerLocalIdentity,
                        approvedPeer: ByteArray, session: UUID, receipt: PrivateStageReceipt,
                        source: PrivateCopyStager,
                        nowNanos: () -> Long = System::nanoTime): PeerTransferSession =
            prepareSendObserved(store,identity,approvedPeer,session,receipt,source,{},nowNanos)

        fun prepareSendObserved(store: PeerTrustStore, identity: PeerLocalIdentity,
                        approvedPeer: ByteArray, session: UUID, receipt: PrivateStageReceipt,
                        source: PrivateCopyStager, progress: (TransferProgress) -> Unit,
                        nowNanos: () -> Long = System::nanoTime): PeerTransferSession {
            val binding = bind(store,approvedPeer)
            var authority: PeerReadGrant? = null
            try {
                val scope = PeerReadGrant.Scope(receipt.operationId,receipt.evidence.bytes,receipt.evidence.sha256)
                val grant = PeerReadGrant.issue(session,scope,binding.record.fingerprint(),source,nowNanos)
                    ?: throw IOException("Peer send approval rejected")
                authority = grant
                val context = PeerTlsContext.create(identity,binding)
                return PeerTransferSession(binding,context,grant) { socket, stopped ->
                    val token = grant.takeToken() ?: throw StagedCopy.Cancelled()
                    PeerTlsTransport.sendEnrolledObserved(socket,binding,session,receipt,grant,token,source,progress,stopped)
                    null
                }
            } catch (failure: Exception) {
                authority?.close()
                binding.close()
                throw failure
            }
        }

        /** The independently confirmed manifest and target precede any network I/O. */
        fun prepareReceive(store: PeerTrustStore, identity: PeerLocalIdentity,
                           approvedPeer: ByteArray, session: UUID, scope: PeerReadGrant.Scope,
                           target: PrivateCopyStager,
                           nowNanos: () -> Long = System::nanoTime): PeerTransferSession =
            prepareReceiveObserved(store,identity,approvedPeer,session,scope,target,{},nowNanos)

        fun prepareReceiveObserved(store: PeerTrustStore, identity: PeerLocalIdentity,
                           approvedPeer: ByteArray, session: UUID, scope: PeerReadGrant.Scope,
                           target: PrivateCopyStager, progress: (TransferProgress) -> Unit,
                           nowNanos: () -> Long = System::nanoTime): PeerTransferSession {
            val binding = bind(store,approvedPeer)
            var authority: PeerReceiveConsent? = null
            try {
                val consent = PeerReceiveConsent.approve(session,scope,binding.record.fingerprint(),target,nowNanos)
                    ?: throw IOException("Peer receive approval rejected")
                authority = consent
                val context = PeerTlsContext.create(identity,binding)
                return PeerTransferSession(binding,context,consent) { socket, stopped ->
                    PeerTlsTransport.receiveEnrolledObserved(socket,binding,consent,target,progress,stopped)
                }
            } catch (failure: Exception) {
                authority?.close()
                binding.close()
                throw failure
            }
        }
    }

    /** One attempt. A null receipt means only a remote private-stage acknowledgement. */
    fun execute(openSocket: (SSLContext) -> SSLSocket): PrivateStageReceipt? =
        executeOwned { context, _ -> openSocket(context) }

    /** Explicit resolved local-network endpoint; no DNS or automatic retry. */
    fun executeConnect(endpoint: InetSocketAddress, local: InetAddress? = null,
                       cancelled: () -> Boolean = { false }): PrivateStageReceipt? =
        executeOwned(cancelled) { context, stopped -> PeerSocketOpening.connect(context,endpoint,local,stopped) }

    /** Explicit short-lived foreground listener. No wildcard or background service. */
    fun executeAccept(local: InetSocketAddress, expectedRemote: InetAddress,
                      cancelled: () -> Boolean = { false },
                      advertise: ((Int) -> AutoCloseable)? = null,
                      onListening: (Int) -> Unit): PrivateStageReceipt? =
        executeOwned(cancelled) { context, stopped ->
            PeerSocketOpening.accept(context,local,expectedRemote,stopped,advertise,onListening)
        }

    private fun executeOwned(cancelled: () -> Boolean = { false },
                             openSocket: (SSLContext, () -> Boolean) -> SSLSocket): PrivateStageReceipt? {
        if (!started.compareAndSet(false,true)) throw IOException("Peer session already used")
        var socket: SSLSocket? = null
        try {
            // The external lifecycle/link callback must be thread-safe and
            // nonblocking. Once cancelled (or failed) it cannot revive.
            val aborted = AtomicBoolean(false)
            fun externallyStopped(): Boolean {
                if (aborted.get() || closed.get()) return true
                if (try { cancelled() } catch (_: Exception) { true }) aborted.set(true)
                return aborted.get() || closed.get()
            }
            fun stopped() = externallyStopped() || binding.isRevoked() || when (authority) {
                is PeerReadGrant -> authority.transportCancelled()
                is PeerReceiveConsent -> authority.transportCancelled()
                else -> true
            }
            if (stopped() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            val connected = openSocket(context,::stopped)
            socket = connected
            if (stopped() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            // Carrier owns the socket and closes the binding on every terminal path.
            return exchange(connected, ::externallyStopped)
        } finally {
            try { socket?.close() } catch (_: Exception) {}
            close()
        }
    }

    override fun close() {
        if (closed.compareAndSet(false,true)) {
            binding.close()
            authority.close()
        }
    }

    override fun toString(): String = "PeerTransferSession(redacted)"
}
