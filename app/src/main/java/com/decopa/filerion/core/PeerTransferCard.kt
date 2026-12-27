package com.decopa.filerion.core

import java.net.InetAddress
import java.util.Base64

/** A bounded, untrusted transfer preview. The card is not a signature,
 * authentication or a grant. Exact enrolled TLS identity and fresh consent
 * are required separately on both devices. No filename, path or token. */
internal object PeerTransferCard {
    private const val PREFIX = "FILERION-TRANSFER-1:"
    private const val RAW = PeerTransferFrame.SIZE + 64
    const val TEXT_SIZE = 212
    private val HEX = "0123456789abcdef"

    data class Preview(val offer: PeerTransferFrame.Message,
                       val sender: String, val recipient: String) {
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

    fun encode(preview: Preview): String? {
        if (preview.offer.kind != PeerTransferFrame.Kind.OFFER ||
            preview.sender == preview.recipient) return null
        val sender = pin(preview.sender) ?: return null
        val recipient = pin(preview.recipient) ?: return null
        val frame = PeerTransferFrame.encode(preview.offer) ?: return null
        return PREFIX + Base64.getEncoder().encodeToString(frame+sender+recipient)
    }

    fun decode(text: String): Preview? {
        if (text.length != TEXT_SIZE || !text.startsWith(PREFIX)) return null
        return try {
            val encoded = text.substring(PREFIX.length)
            val bytes = Base64.getDecoder().decode(encoded)
            if (bytes.size != RAW || Base64.getEncoder().encodeToString(bytes) != encoded) return null
            val offer = PeerTransferFrame.decode(bytes.copyOfRange(0,PeerTransferFrame.SIZE)) ?: return null
            val preview = Preview(offer,hex(bytes.copyOfRange(80,112)),hex(bytes.copyOfRange(112,144)))
            if (encode(preview) == text) preview else null
        } catch (_: IllegalArgumentException) { null }
    }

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
