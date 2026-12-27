package com.decopa.filerion.core

import java.io.IOException
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLSocket

/**
 * One-shot TLS 1.3 carrier for a connected, fresh, dedicated SSLSocket.
 * The trusted controller supplies an independently enrolled exact peer
 * certificate SHA-256 and a correctly configured local-key/trust context.
 * No trust-all, automatic enrollment, discovery, listener, fallback, or retry
 * is provided here. Neither an advertised fingerprint nor a request field is
 * acceptable as enrollment. Both sides must present certificates.
 *
 * Takes ownership of the socket and send token on every path. Cancellation
 * callbacks must be thread-safe, nonblocking and monotonic. A short-lived
 * watchdog closes the socket on cancellation/deadline to interrupt blocking
 * I/O; provider-level close latency is not a hard real-time guarantee.
 */
internal object PeerTlsTransport {
    private const val READ_TIMEOUT_MS = 15_000
    private const val WATCH_INTERVAL_MS = 50L
    private const val JOIN_MS = 1_000L
    // Process-wide, no queue: at most two active connections/watchdogs.
    private val slots = Semaphore(2)

    fun send(socket: SSLSocket, expectedPeer: ByteArray, session: UUID,
             receipt: PrivateStageReceipt, grant: PeerReadGrant, token: ByteArray,
             stager: PrivateCopyStager, cancelled: () -> Boolean = { false }) {
        try {
            run(socket,expectedPeer,{ grant.transportCancelled() || cancelled() }) { fingerprint,stopped ->
                PeerTransferExchange.send(session,receipt,grant,token,fingerprint,
                    stager,socket.inputStream,socket.outputStream,stopped)
            }
        } finally {
            token.fill(0)
            grant.release()
        }
    }

    fun receive(socket: SSLSocket, expectedPeer: ByteArray, consent: PeerReceiveConsent,
                stager: PrivateCopyStager, cancelled: () -> Boolean = { false }): PrivateStageReceipt =
        try {
            run(socket,expectedPeer,{ consent.transportCancelled() || cancelled() }) { fingerprint,stopped ->
                PeerTransferExchange.receive(consent,fingerprint,stager,
                    socket.inputStream,socket.outputStream,stopped)
            }
        } finally { consent.release() }

    private fun <T> run(socket: SSLSocket, expectedPeer: ByteArray,
                        cancelled: () -> Boolean,
                        exchange: (ByteArray, () -> Boolean) -> T): T {
        if (!slots.tryAcquire()) {
            try { socket.close() } catch (_: Exception) {}
            throw IOException("Peer TLS capacity exhausted")
        }
        val done = AtomicBoolean(false)
        val aborted = AtomicBoolean(false)
        val owner = Thread.currentThread()
        val started = System.nanoTime()
        var watchdog: Thread? = null
        var actual: ByteArray? = null
        var pin: ByteArray? = null
        fun stopped(): Boolean {
            if (aborted.get()) return true
            val stop = owner.isInterrupted ||
                System.nanoTime()-started >= PeerReadGrant.LIFETIME_NANOS ||
                try { cancelled() } catch (_: Exception) { true }
            if (stop) aborted.set(true)
            return aborted.get()
        }
        fun check() { if (stopped()) throw StagedCopy.Cancelled() }
        fun closeSocket() { try { socket.close() } catch (_: Exception) {} }
        try {
            check()
            if (expectedPeer.size != 32 || !socket.isConnected || socket.isClosed ||
                "TLSv1.3" !in socket.supportedProtocols)
                throw IOException("Peer TLS admission rejected")
            val expected = expectedPeer.copyOf()
            pin = expected
            socket.enabledProtocols = arrayOf("TLSv1.3")
            socket.soTimeout = READ_TIMEOUT_MS
            socket.setSoLinger(false,0)
            if (!socket.useClientMode) socket.needClientAuth = true
            watchdog = Thread({
                try {
                    while (!done.get()) {
                        if (stopped()) {
                            if (!done.get()) closeSocket()
                            break
                        }
                        Thread.sleep(WATCH_INTERVAL_MS)
                    }
                } catch (_: InterruptedException) {
                    // Normal owner cleanup.
                }
            },"filerion-peer-tls-watch").apply { isDaemon = true; start() }

            socket.startHandshake()
            check()
            val session = socket.session
            if (!session.isValid || session.protocol != "TLSv1.3" ||
                session.localCertificates.isNullOrEmpty())
                throw IOException("Peer TLS authentication rejected")
            val cert = session.peerCertificates.firstOrNull() as? X509Certificate
                ?: throw IOException("Peer TLS certificate unavailable")
            cert.checkValidity()
            val fingerprint = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            actual = fingerprint
            if (!MessageDigest.isEqual(expected,fingerprint))
                throw IOException("Peer TLS identity rejected")
            check()
            val result = exchange(fingerprint,::stopped)
            check()
            return result
        } catch (_: Exception) {
            if (stopped()) throw StagedCopy.Cancelled()
            throw IOException("Peer TLS exchange failed")
        } finally {
            done.set(true)
            watchdog?.interrupt()
            // An already interrupted owner must still finish bounded cleanup.
            var interrupted = Thread.interrupted()
            try {
                closeSocket()
                val joinStarted = System.nanoTime()
                val worker = watchdog
                while (worker != null && worker.isAlive) {
                    val remaining = JOIN_MS*1_000_000L - (System.nanoTime()-joinStarted)
                    if (remaining <= 0L) break
                    try {
                        worker.join((remaining/1_000_000L).coerceAtLeast(1L))
                    } catch (_: InterruptedException) { interrupted = true }
                }
                // If cleanup cannot be confirmed, keep the admission spent.
                if (worker?.isAlive != true && socket.isClosed) slots.release()
            } finally {
                actual?.fill(0)
                pin?.fill(0)
                if (interrupted) owner.interrupt()
            }
        }
    }
}
