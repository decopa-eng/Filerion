package com.decopa.filerion.core

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * One foreground exchange over a dedicated, already authenticated, encrypted
 * duplex channel. This is not a socket, authentication or discovery provider.
 * The trusted caller supplies the actual peer fingerprint, maintains channel
 * identity, owns both streams, and must close the transport on every return
 * (including failure), interrupting blocked I/O on cancellation/deadline.
 * Never multiplex/reuse the channel or retry automatically.
 *
 * OFFER -> READY -> exact body -> BODY_END -> PRIVATE_VERIFIED.
 * A matching remote report is only the peer's private-stage acknowledgement,
 * not external publication, durability, or independent proof of remote bytes.
 */
internal object PeerTransferExchange {
    private class Deadline(private val cancelled: () -> Boolean,
                           private val now: () -> Long) {
        private val started = now()
        private var last = 0L
        fun stopped(): Boolean {
            if (Thread.currentThread().isInterrupted || cancelled()) return true
            val elapsed = try { now()-started } catch (_: Exception) { return true }
            if (elapsed < last || elapsed >= PeerReadGrant.LIFETIME_NANOS) return true
            last = elapsed
            return false
        }
    }

    private fun check(stopped: () -> Boolean) {
        if (stopped() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
    }

    private fun readFrame(input: InputStream, stopped: () -> Boolean): PeerTransferFrame.Message {
        val bytes = ByteArray(PeerTransferFrame.SIZE)
        var offset = 0
        while (offset < bytes.size) {
            check(stopped)
            val n = input.read(bytes,offset,bytes.size-offset)
            check(stopped)
            if (n < 0) throw EOFException("Incomplete peer frame")
            if (n == 0 || n > bytes.size-offset) throw IOException("Invalid peer frame progress")
            offset += n
        }
        return PeerTransferFrame.decode(bytes) ?: throw IOException("Invalid peer frame")
    }

    private fun writeFrame(output: OutputStream, frame: PeerTransferFrame.Message,
                           stopped: () -> Boolean) {
        val bytes = PeerTransferFrame.encode(frame) ?: throw IOException("Invalid peer frame")
        check(stopped)
        output.write(bytes)
        check(stopped)
        output.flush()
        check(stopped)
    }

    private fun expect(input: InputStream, offer: PeerTransferFrame.Message,
                       kind: PeerTransferFrame.Kind, stopped: () -> Boolean) {
        if (readFrame(input,stopped) != offer.copy(kind=kind))
            throw IOException("Unexpected peer response")
    }

    /** Borrowed input: exact logical EOF without consuming the next control frame. */
    private class Body(private val input: InputStream, private var remaining: Long,
                       private val stopped: () -> Boolean) : InputStream() {
        private var closed = false
        override fun read(): Int {
            val one = ByteArray(1)
            val n = read(one,0,1)
            return if (n < 0) -1 else one[0].toInt() and 255
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (offset < 0 || length < 0 || length > buffer.size-offset) throw IndexOutOfBoundsException()
            if (closed) throw IOException("Peer body closed")
            if (length == 0) return 0
            check(stopped)
            if (remaining == 0L) return -1
            val request = minOf(remaining,length.toLong()).toInt()
            val n = input.read(buffer,offset,request)
            check(stopped)
            if (n < 0) throw EOFException("Incomplete peer body")
            if (n == 0 || n > request) throw IOException("Invalid peer body progress")
            remaining -= n.toLong()
            return n
        }
        override fun close() { closed = true }
    }

    /** Token ownership transfers to this method and is always cleared. */
    fun send(session: UUID, receipt: PrivateStageReceipt, grant: PeerReadGrant,
             token: ByteArray, channelFingerprint: ByteArray, stager: PrivateCopyStager,
             input: InputStream, output: OutputStream, cancelled: () -> Boolean = { false },
             nowNanos: () -> Long = System::nanoTime) =
        sendObserved(session,receipt,grant,token,channelFingerprint,stager,input,output,cancelled,{},nowNanos)

    internal fun sendObserved(session: UUID, receipt: PrivateStageReceipt, grant: PeerReadGrant,
             token: ByteArray, channelFingerprint: ByteArray, stager: PrivateCopyStager,
             input: InputStream, output: OutputStream, cancelled: () -> Boolean,
             progress: (TransferProgress) -> Unit, nowNanos: () -> Long = System::nanoTime) {
        try {
            val deadline = Deadline(cancelled,nowNanos)
            val scope = PeerReadGrant.Scope(receipt.operationId,receipt.evidence.bytes,receipt.evidence.sha256)
            val offer = PeerTransferFrame.Message(PeerTransferFrame.Kind.OFFER,session,scope)
            check(deadline::stopped)
            val lease = grant.redeem(session,scope,channelFingerprint,token)
                ?: throw IOException("Peer send not authorized")
            token.fill(0)
            try {
                if (!lease.authorizesSource(stager)) throw IOException("Peer source not authorized")
                fun pending() = deadline.stopped() || !lease.isActive()
                stager.streamToPeerObserved(receipt,lease,output,deadline::stopped,progress,
                    beforeBody={
                        writeFrame(output,offer,::pending)
                        expect(input,offer,PeerTransferFrame.Kind.READY,::pending)
                    }) {
                    writeFrame(output,offer.copy(kind=PeerTransferFrame.Kind.BODY_END),::pending)
                    expect(input,offer,PeerTransferFrame.Kind.PRIVATE_VERIFIED,::pending)
                }
            } finally {
                lease.release()
            }
        } finally {
            token.fill(0)
            grant.release()
        }
    }

    /** Report only after the approved body, end frame and private checkpoint succeed. */
    fun receive(consent: PeerReceiveConsent, channelFingerprint: ByteArray,
                stager: PrivateCopyStager, input: InputStream, output: OutputStream,
                cancelled: () -> Boolean = { false }, nowNanos: () -> Long = System::nanoTime): PrivateStageReceipt =
        receiveObserved(consent,channelFingerprint,stager,input,output,cancelled,{},nowNanos)

    internal fun receiveObserved(consent: PeerReceiveConsent, channelFingerprint: ByteArray,
                stager: PrivateCopyStager, input: InputStream, output: OutputStream,
                cancelled: () -> Boolean, progress: (TransferProgress) -> Unit,
                nowNanos: () -> Long = System::nanoTime): PrivateStageReceipt {
        try {
            val deadline = Deadline(cancelled,nowNanos)
            val offer = readFrame(input,deadline::stopped)
            if (offer.kind != PeerTransferFrame.Kind.OFFER) throw IOException("Expected peer offer")
            fun pending() = deadline.stopped() || !consent.isActive()
            return consent.receiveAndConfirm(offer.session,offer.scope,channelFingerprint,stager,
                deadline::stopped,progress,confirm={
                    writeFrame(output,offer.copy(kind=PeerTransferFrame.Kind.PRIVATE_VERIFIED),::pending)
                }) { consume ->
                writeFrame(output,offer.copy(kind=PeerTransferFrame.Kind.READY),::pending)
                consume({ Body(input,offer.scope.bytes,::pending) },::pending)
                expect(input,offer,PeerTransferFrame.Kind.BODY_END,::pending)
            }
        } finally {
            consent.release()
        }
    }
}
