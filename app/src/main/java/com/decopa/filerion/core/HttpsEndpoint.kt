package com.decopa.filerion.core

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

/** Origin identity and conservative path construction only, not a trusted peer or session.
 * First Connect slice: HTTPS, ASCII DNS names and canonical IPv4; no resolution or network I/O.
 * No credentials, redirects, query tokens or caller-supplied encoded path.
 */
internal class HttpsEndpoint private constructor(val host: String, val port: Int) {
    companion object {
        private val label = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
        private val ipv4Part = Regex("0|[1-9][0-9]{0,2}")
        private val numeric = Regex("[0-9.]+")
        private val hexAddress = Regex("(?i)0x[0-9a-f]+")

        fun parse(value: String): HttpsEndpoint? =
            parseAuthority(value,"https",443)?.let { (host,port) -> HttpsEndpoint(host,port) }

        /** Shared conservative origin grammar for explicitly selected protocols. */
        internal fun parseAuthority(value: String, scheme: String, defaultPort: Int): Pair<String,Int>? {
            if (value.length !in (scheme.length+4)..512 || value.any { it.code !in 33..126 }) return null
            val uri = try { URI(value) } catch (_: URISyntaxException) { return null }
            if (!uri.scheme.equals(scheme, ignoreCase = true) || uri.isOpaque ||
                uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null ||
                uri.rawPath !in listOf("", "/")) return null
            val original = uri.host ?: return null
            val host = original.lowercase(Locale.ROOT)
            if (host.length !in 1..253 || host.endsWith('.') || hexAddress.matches(host)) return null
            val labels = host.split('.')
            if (numeric.matches(host)) {
                if (labels.size != 4 || labels.any { !ipv4Part.matches(it) || it.toInt() > 255 }) return null
            } else {
                if (labels.any { !label.matches(it) } || labels.last().first() !in 'a'..'z') return null
            }
            val port = if (uri.port == -1) defaultPort else uri.port
            if (port !in 1..65535) return null
            // Reconstruct the exact authority to reject empty/ambiguous port syntax.
            val expected = if (uri.port == -1) original else "$original:$port"
            if (uri.rawAuthority != expected) return null
            return host to port
        }
    }

    fun sameOrigin(other: HttpsEndpoint): Boolean = host == other.host && port == other.port

    /** Separate raw, portable components; no encoded separators or traversal.
     * Returned ASCII URI uses only this endpoint's origin, never a supplied absolute URL.
     */
    fun resource(components: List<String>, collection: Boolean): URI? {
        if (components.size > 32 || components.isEmpty() && !collection) return null
        if (components.any { DestinationNamePolicy.rejection(it) != null ||
                '%' in java.text.Normalizer.normalize(it, java.text.Normalizer.Form.NFKC) }) return null
        val path = "/" + components.joinToString("/") + if (collection && components.isNotEmpty()) "/" else ""
        val uri = try {
            URI("https", null, host, if (port == 443) -1 else port, path, null, null)
        } catch (_: URISyntaxException) { return null }
        val ascii = uri.toASCIIString()
        if (ascii.length > 8192) return null
        return URI(ascii)
    }
}
