package com.decopa.filerion.core

import java.nio.ByteBuffer
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class PeerTransferFrameTest {
    private val session = UUID.fromString("00112233-4455-6677-8899-aabbccddeeff")
    private val stage = UUID.fromString("11223344-5566-7788-99aa-bbccddeeff00")
    private val digest = "0123456789abcdef".repeat(4)
    private val scope = PeerReadGrant.Scope(stage,3,digest)
    private val offer = PeerTransferFrame.Message(PeerTransferFrame.Kind.OFFER,session,scope)
    private fun encoded() = requireNotNull(PeerTransferFrame.encode(offer))

    @Test fun exactCanonicalOfferFrameAndRoundTrip() {
        val frame = encoded()
        assertEquals(80,frame.size)
        assertArrayEquals(byteArrayOf(70,76,82,80,1,1,0,0),frame.copyOfRange(0,8))
        assertEquals(3L,ByteBuffer.wrap(frame).getLong(40))
        assertEquals(1,frame[48].toInt())
        assertEquals(0xef.toByte(),frame[55])
        assertEquals(offer,PeerTransferFrame.decode(frame))
        assertArrayEquals(frame,PeerTransferFrame.encode(requireNotNull(PeerTransferFrame.decode(frame))))
    }

    @Test fun allTruncationsAndTrailingBytesRejected() {
        val frame = encoded()
        for (length in 0 until frame.size) assertNull(PeerTransferFrame.decode(frame.copyOf(length)))
        assertNull(PeerTransferFrame.decode(frame+byteArrayOf(0)))
        assertNull(PeerTransferFrame.decode(ByteArray(8192)))
    }

    @Test fun wrongMagicVersionTypeAndReservedBitsRejected() {
        for ((offset,value) in listOf(0 to 0,3 to 0,4 to 2,5 to 0,5 to 5,6 to 1,7 to 1)) {
            val frame = encoded()
            frame[offset] = value.toByte()
            assertNull(PeerTransferFrame.decode(frame))
        }
    }

    @Test fun sizeBoundsEnforcedOnEncodeAndDecode() {
        for (size in listOf(-1L,PeerReadGrant.MAX_BYTES+1,Long.MAX_VALUE,Long.MIN_VALUE)) {
            assertNull(PeerTransferFrame.encode(offer.copy(scope=scope.copy(bytes=size))))
            val frame = encoded()
            ByteBuffer.wrap(frame).putLong(40,size)
            assertNull(PeerTransferFrame.decode(frame))
        }
        for (size in listOf(0L,PeerReadGrant.MAX_BYTES)) {
            val message = offer.copy(scope=scope.copy(bytes=size))
            assertEquals(message,PeerTransferFrame.decode(requireNotNull(PeerTransferFrame.encode(message))))
        }
    }

    @Test fun malformedDigestCannotEncode() {
        for (value in listOf("",digest.dropLast(1),digest.uppercase(),"g".repeat(64))) {
            assertNull(PeerTransferFrame.encode(offer.copy(scope=scope.copy(sha256=value))))
        }
    }

    @Test fun privateVerificationMustMatchExactSessionScopeAndDirection() {
        val report = offer.copy(kind=PeerTransferFrame.Kind.PRIVATE_VERIFIED)
        assertEquals(report,PeerTransferFrame.decode(requireNotNull(PeerTransferFrame.encode(report))))
        assertTrue(PeerTransferFrame.matchesPrivateVerified(offer,report))
        assertFalse(PeerTransferFrame.matchesPrivateVerified(offer,offer))
        assertFalse(PeerTransferFrame.matchesPrivateVerified(report,offer))
        assertFalse(PeerTransferFrame.matchesPrivateVerified(offer,report.copy(session=UUID.randomUUID())))
        assertFalse(PeerTransferFrame.matchesPrivateVerified(offer,report.copy(scope=scope.copy(stageId=UUID.randomUUID()))))
        assertFalse(PeerTransferFrame.matchesPrivateVerified(offer,report.copy(scope=scope.copy(bytes=4))))
        assertFalse(PeerTransferFrame.matchesPrivateVerified(offer,report.copy(scope=scope.copy(sha256="a".repeat(64)))))
        val invalidOffer = offer.copy(scope=scope.copy(bytes=-1))
        assertFalse(PeerTransferFrame.matchesPrivateVerified(invalidOffer,invalidOffer.copy(kind=report.kind)))
    }

    @Test fun mutableInputCannotChangeDecodedIdentityAndDescriptionIsRedacted() {
        val frame = encoded()
        val decoded = requireNotNull(PeerTransferFrame.decode(frame))
        frame.fill(0)
        assertEquals(offer,decoded)
        assertEquals("PeerTransferFrame.Message(redacted)",decoded.toString())
    }
}
