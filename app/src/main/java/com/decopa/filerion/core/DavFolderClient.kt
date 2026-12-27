package com.decopa.filerion.core

import java.io.IOException
import java.io.InterruptedIOException
import java.net.URI

/** Immutable request description for a future reviewed transport. No arbitrary method,
 * caller headers, body, redirects or URL input. Optional exact-request single-use credential.
 * No network implementation.
 */
internal class DavPropfindRequest internal constructor(val uri: URI,
                                                     private val credential: DavBasicCredential? = null) {
    /** Trusted transport only; never log the returned value. */
    fun takeBasicAuthorization(): String? = credential?.take(uri)
    override fun toString(): String = "DavPropfindRequest(redacted)"
    val method: String get() = "PROPFIND"
    val depth: String get() = "1"
    val contentType: String get() = "application/xml; charset=UTF-8"
    val accept: String get() = "application/xml, text/xml"
    val acceptEncoding: String get() = "identity"
    val maxResponseBytes: Int get() = 1024 * 1024
    fun body(): ByteArray = (
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
        "<d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/>" +
        "<d:getcontentlength/></d:prop></d:propfind>"
    ).toByteArray(Charsets.UTF_8)
}

/** Trusted transport evidence is application-visible, not a TLS proof.
 * The eventual implementation must enforce byte bounds during reads, TLS, no
 * redirects/retries or ambient credentials before returning. No default transport.
 */
internal data class DavPropfindResponse(val uri: URI, val status: Int,
                                         val contentType: String?, val body: ByteArray)
internal fun interface DavPropfindTransport {
    fun execute(request: DavPropfindRequest, cancelled: () -> Boolean): DavPropfindResponse
}

internal class DavFolderClient(private val transport: DavPropfindTransport) {
    companion object {
        private val xmlType = Regex("""(?i)(application/xml|text/xml)(?:[ \t]*;[ \t]*charset[ \t]*=[ \t]*(?:UTF-8|"UTF-8"))?""")
    }
    private fun reject(): Nothing = throw IOException("WebDAV listing request failed")
    fun list(endpoint: HttpsEndpoint, components: List<String>,
             cancelled: () -> Boolean = { false }): DavListing =
        listInternal(endpoint,components,null,cancelled)

    fun listAuthenticated(endpoint: HttpsEndpoint, components: List<String>,
                          credential: DavBasicCredential,
                          cancelled: () -> Boolean = { false }): DavListing {
        if (!credential.tryClaim()) reject()
        return credential.use { listInternal(endpoint,components,it,cancelled) }
    }

    private fun listInternal(endpoint: HttpsEndpoint, components: List<String>,
                             credential: DavBasicCredential?, cancelled: () -> Boolean): DavListing {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted)
                throw InterruptedIOException("WebDAV cancelled")
        }
        check()
        // Snapshot component list before invoking the transport.
        if (components.size > 32) reject()
        val folder = components.toList()
        val target = endpoint.resource(folder,true) ?: reject()
        if (credential != null && !credential.permits(target)) reject()
        val request = DavPropfindRequest(target,credential)
        try {
            val response = transport.execute(request,cancelled)
            check()
            if (credential != null && !credential.wasConsumed()) reject()
            if (response.uri != target || response.status != 207 ||
                response.body.isEmpty() || response.body.size > request.maxResponseBytes ||
                response.contentType?.let { it.length <= 256 && xmlType.matches(it) } != true) reject()
            val result = WebDavListing.parse(endpoint,folder,response.body.copyOf(),cancelled)
            check()
            return result
        } catch (e: InterruptedIOException) {
            check()
            throw InterruptedIOException("WebDAV interrupted")
        } catch (e: Exception) {
            check()
            throw IOException("WebDAV listing request failed",e)
        }
    }
}
