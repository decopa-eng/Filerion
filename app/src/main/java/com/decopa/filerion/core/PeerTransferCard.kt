package com.decopa.filerion.core

import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID
import java.util.Base64

/** A bounded, untrusted transfer preview. The card is not a signature,
 * authentication or a grant. Exact enrolled TLS identity and fresh consent
 * are required separately on both devices. V2 binds optional display name and
 * declared MIME to the exact TLS offer session; no path, token or execution authority. */
internal object PeerTransferCard {
    private const val PREFIX = "FILERION-TRANSFER-1:"
    private const val RAW = PeerTransferFrame.SIZE + 64
    const val TEXT_SIZE = 212
    private const val NAMED_PREFIX = "FILERION-TRANSFER-2:"
    private const val NAMED_HEADER = RAW + 16 + 4
    const val MAX_TEXT = 920
    private val HEX = "0123456789abcdef"

    data class Metadata(val name: String, val mime: String) {
        override fun toString(): String = "PeerTransferCard.Metadata(redacted)"
    }

    fun metadata(name: String?, mime: String?): Metadata? =
        if (name != null && mime != null && DestinationNamePolicy.rejection(name) == null &&
            ExportPolicy.validMime(mime)) Metadata(name,mime) else null

    data class Preview(val offer: PeerTransferFrame.Message,
                       val sender: String, val recipient: String,
                       val metadata: Metadata? = null, val nonce: UUID? = null) {
        override fun toString(): String = "PeerTransferCard.Preview(redacted)"
    }

    fun hex(pin: ByteArray): String = buildString(pin.size*2) {
        for (byte in pin) {
            val n = byte.toInt() and 255
            append(HEX[n ushr 4]); append(HEX[n and 15])
        }
    }

    private fun pin(text: String): ByteArray? {
        if (text.length != 64 || text.any { it !in HEX }) return null
        return ByteArray(32) { i ->
            ((HEX.indexOf(text[2*i]) shl 4) or HEX.indexOf(text[2*i+1])).toByte()
        }
    }

    /** Derive a fresh 128-bit session identifier from a random nonce and the
     * complete named preview. The unchanged TLS OFFER frame authenticates that
     * identifier; altering the card cannot preserve the sender's expected session.
     * The card itself is public, not signed, and still needs explicit approval. */
    private fun namedSession(preview: Preview, payload: ByteArray): UUID? {
        val frame = PeerTransferFrame.encode(preview.offer.copy(session=UUID(0,0))) ?: return null
        val sender = pin(preview.sender) ?: return null
        val recipient = pin(preview.recipient) ?: return null
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(NAMED_PREFIX.toByteArray(Charsets.US_ASCII))
        digest.update(frame); digest.update(sender); digest.update(recipient); digest.update(payload)
        val value = ByteBuffer.wrap(digest.digest())
        return UUID(value.long,value.long)
    }

    private fun namedPayload(preview: Preview): ByteArray? {
        val data = preview.metadata ?: return null
        val nonce = preview.nonce ?: return null
        if (metadata(data.name,data.mime) != data) return null
        val name = data.name.toByteArray(Charsets.UTF_8)
        val mime = data.mime.toByteArray(Charsets.US_ASCII)
        return ByteBuffer.allocate(20+name.size+mime.size)
            .putLong(nonce.mostSignificantBits).putLong(nonce.leastSignificantBits)
            .putShort(name.size.toShort()).putShort(mime.size.toShort()).put(name).put(mime).array()
    }

    fun named(offer: PeerTransferFrame.Message, sender: String, recipient: String,
              data: Metadata): Preview? {
        val preview = Preview(offer,sender,recipient,data,UUID.randomUUID())
        val payload = namedPayload(preview) ?: return null
        val session = namedSession(preview,payload) ?: return null
        val result = preview.copy(offer=offer.copy(session=session))
        return result.takeIf { encode(it) != null }
    }

    fun encode(preview: Preview): String? {
        if (preview.offer.kind != PeerTransferFrame.Kind.OFFER ||
            preview.sender == preview.recipient) return null
        val sender = pin(preview.sender) ?: return null
        val recipient = pin(preview.recipient) ?: return null
        val frame = PeerTransferFrame.encode(preview.offer) ?: return null
        if (preview.metadata == null && preview.nonce == null)
            return PREFIX + Base64.getEncoder().encodeToString(frame+sender+recipient)
        val payload = namedPayload(preview) ?: return null
        if (namedSession(preview,payload) != preview.offer.session) return null
        return (NAMED_PREFIX + Base64.getEncoder().encodeToString(frame+sender+recipient+payload))
            .takeIf { it.length <= MAX_TEXT }
    }

    fun decode(text: String): Preview? {
        val named = text.startsWith(NAMED_PREFIX)
        if (named) {
            if (text.length !in TEXT_SIZE+1..MAX_TEXT) return null
        } else if (text.length != TEXT_SIZE || !text.startsWith(PREFIX)) return null
        return try {
            val encoded = text.substring(if (named) NAMED_PREFIX.length else PREFIX.length)
            val bytes = Base64.getDecoder().decode(encoded)
            if ((!named && bytes.size != RAW) || (named && bytes.size !in NAMED_HEADER+4..NAMED_HEADER+511) ||
                Base64.getEncoder().encodeToString(bytes) != encoded) return null
            val offer = PeerTransferFrame.decode(bytes.copyOfRange(0,PeerTransferFrame.SIZE)) ?: return null
            val sender = hex(bytes.copyOfRange(80,112))
            val recipient = hex(bytes.copyOfRange(112,144))
            val preview = if (named) {
                val buffer = ByteBuffer.wrap(bytes,RAW,bytes.size-RAW)
                val nonce = UUID(buffer.long,buffer.long)
                val nameSize = buffer.short.toInt() and 65535
                val mimeSize = buffer.short.toInt() and 65535
                if (nameSize !in 1..255 || mimeSize !in 3..256 ||
                    buffer.remaining() != nameSize+mimeSize) return null
                val name = ByteArray(nameSize); val mime = ByteArray(mimeSize)
                buffer.get(name); buffer.get(mime)
                val data = metadata(name.toString(Charsets.UTF_8),mime.toString(Charsets.US_ASCII)) ?: return null
                if (!data.name.toByteArray(Charsets.UTF_8).contentEquals(name) ||
                    !data.mime.toByteArray(Charsets.US_ASCII).contentEquals(mime)) return null
                Preview(offer,sender,recipient,data,nonce)
            } else Preview(offer,sender,recipient)
            if (encode(preview) == text) preview else null
        } catch (_: IllegalArgumentException) { null }
    }

    /** Ephemeral session label and untrusted numeric NSD routing hint. */
    fun discoveryName(session: UUID): String = "Filerion-"+session.toString()

    fun discoveryEndpoint(address: InetAddress, port: Int): InetSocketAddress? =
        if (!address.isLoopbackAddress && PeerSocketOpening.localAddress(address) &&
            port in 1024..65535) InetSocketAddress(address,port) else null

    /** Strict numeric IPv4 only; never resolve hostnames. */
    fun address(text: String): InetAddress? {
        if (text.length !in 7..15) return null
        val parts = text.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in parts.indices) {
            val part = parts[i]
            if (part.length !in 1..3 || part.any { it !in '0'..'9' } ||
                (part.length > 1 && part[0] == '0')) return null
            val n = part.toIntOrNull() ?: return null
            if (n !in 0..255) return null
            bytes[i] = n.toByte()
        }
        return InetAddress.getByAddress(bytes).takeIf { PeerSocketOpening.localAddress(it) }
    }

    fun port(text: String): Int? {
        if (text.length !in 1..5 || text[0] == '0' || text.any { it !in '0'..'9' }) return null
        return text.toIntOrNull()?.takeIf { it in 1024..65535 }
    }
}

/** A discovery result is only a routing hint. Reject conflicting, lost or
 * withdrawn observations permanently rather than retaining a stale endpoint.
 * Callbacks are serialized here; network/permission authority is checked by
 * the owning foreground operation independently. */
internal class PeerDiscoveryHint(private val admits: (InetAddress) -> Boolean) {
    private var candidate: InetSocketAddress? = null
    private var terminal = false

    @Synchronized fun update(addresses: List<InetAddress>, port: Int) {
        if (terminal) return
        if (addresses.size !in 1..8) { invalidate(); return }
        val endpoints = try {
            addresses.mapNotNull { PeerTransferCard.discoveryEndpoint(it,port) }
                .filter { admits(it.address) }.distinct()
        } catch (_: Exception) { invalidate(); return }
        val next = endpoints.singleOrNull()
        if (next == null || (candidate != null && candidate != next)) {
            invalidate()
            return
        }
        candidate = next
    }

    @Synchronized fun invalidate() {
        terminal = true
        candidate = null
    }

    @Synchronized fun failed(): Boolean = terminal

    @Synchronized fun finish(): InetSocketAddress? {
        if (terminal) return null
        val result = candidate
        invalidate()
        return result
    }
    override fun toString() = "PeerDiscoveryHint(redacted)"
}
