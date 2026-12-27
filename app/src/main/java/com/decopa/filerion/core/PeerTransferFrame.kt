package com.decopa.filerion.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * Internal fixed-size v1 message contract, not a network implementation.
 * Requires an independently authenticated encrypted channel, explicit consent
 * and a matching live session. No credentials, paths or filenames in the frame.
 * A receiver's VERIFIED report is an acknowledgement of its private staging,
 * not evidence of external publication, durable storage or independently proven
 * remote contents. Unknown versions/types/reserved bits fail closed.
 */
internal object PeerTransferFrame {
    const val SIZE = 80
    private const val MAGIC = 0x464c5250 // FLRP
    private const val VERSION = 1
    private val digestPattern = Regex("[0-9a-f]{64}")
    private const val HEX = "0123456789abcdef"

    internal enum class Kind(val code: Int) { OFFER(1), PRIVATE_VERIFIED(2), READY(3), BODY_END(4) }

    internal data class Message(val kind: Kind, val session: UUID, val scope: PeerReadGrant.Scope) {
        override fun toString(): String = "PeerTransferFrame.Message(redacted)"
    }

    fun encode(message: Message): ByteArray? {
        val scope = message.scope
        if (scope.bytes !in 0..PeerReadGrant.MAX_BYTES || !digestPattern.matches(scope.sha256)) return null
        val buffer = ByteBuffer.allocate(SIZE).order(ByteOrder.BIG_ENDIAN)
        buffer.putInt(MAGIC)
        buffer.put(VERSION.toByte())
        buffer.put(message.kind.code.toByte())
        buffer.putShort(0.toShort())
        putId(buffer,message.session)
        putId(buffer,scope.stageId)
        buffer.putLong(scope.bytes)
        for (i in 0 until 32) {
            val high = HEX.indexOf(scope.sha256[i*2])
            val low = HEX.indexOf(scope.sha256[i*2+1])
            buffer.put(((high shl 4) or low).toByte())
        }
        check(!buffer.hasRemaining())
        return buffer.array()
    }

    /** Decode exactly one isolated frame. Transport must bound input before allocation. */
    fun decode(frame: ByteArray): Message? {
        if (frame.size != SIZE) return null
        val buffer = ByteBuffer.wrap(frame).order(ByteOrder.BIG_ENDIAN)
        if (buffer.int != MAGIC || buffer.get().toInt() != VERSION) return null
        val kindCode = buffer.get().toInt()
        val kind = Kind.entries.firstOrNull { it.code == kindCode } ?: return null
        if (buffer.short.toInt() != 0) return null
        val session = readId(buffer)
        val stage = readId(buffer)
        val bytes = buffer.long
        if (bytes !in 0..PeerReadGrant.MAX_BYTES) return null
        val digest = CharArray(64)
        for (i in 0 until 32) {
            val value = buffer.get().toInt() and 255
            digest[i*2] = HEX[value ushr 4]
            digest[i*2+1] = HEX[value and 15]
        }
        return Message(kind,session,PeerReadGrant.Scope(stage,bytes,digest.concatToString()))
    }

    /** Caller must first verify channel identity, session lifetime and sequencing. */
    fun matchesPrivateVerified(offer: Message, report: Message): Boolean =
        offer.kind == Kind.OFFER && report.kind == Kind.PRIVATE_VERIFIED &&
            offer.session == report.session && offer.scope == report.scope &&
            offer.scope.bytes in 0..PeerReadGrant.MAX_BYTES &&
            digestPattern.matches(offer.scope.sha256)

    private fun putId(buffer: ByteBuffer, id: UUID) {
        buffer.putLong(id.mostSignificantBits)
        buffer.putLong(id.leastSignificantBits)
    }

    private fun readId(buffer: ByteBuffer): UUID = UUID(buffer.long,buffer.long)
}
