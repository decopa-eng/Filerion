package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.URI
import java.util.UUID

/** Only trusted transport implementations may use this request. No arbitrary URL,
 * request headers, range, redirects, automatic retries or mutation.
 */
internal class DavFileRequest internal constructor(val uri: URI, val expectedBytes: Long,
                                                    private val credential: DavBasicCredential?, val ifMatch: String? = null) {
    val method: String get() = "GET"
    val acceptEncoding: String get() = "identity"
    fun takeBasicAuthorization(): String? = credential?.take(uri)
    override fun toString(): String = "DavFileRequest(redacted)"
}

/** Transport owns the connection and unopened body; openBody transfers ownership
 * of one stream to the consumer. close must release the remaining resources even
 * on metadata rejection. Implementations must enforce TLS, exact URI, no redirects,
 * timeout/cancellation, strict bounded headers and duplicate/framing checks.
 */
internal interface DavFileResponse : AutoCloseable {
    val uri: URI
    val status: Int
    val contentLength: Long?
    val contentEncoding: String?
    val contentRange: String?
    val entityTag: String? get() = null
    fun openBody(): InputStream
}

internal fun interface DavFileTransport {
    fun open(request: DavFileRequest, cancelled: () -> Boolean): DavFileResponse
}

/** Read-only import into the existing private verified workspace; no publication.
 * Exact observed row identity, canonical direct-child URI and known length are
 * required, plus a strong opaque entity tag from the selected listing and an
 * exact matching response to conditional GET. This is server-asserted version
 * identity, not an independent digest or proof of server honesty.
 * No default transport or network permission.
 */
internal class DavFileImporter(private val transport: DavFileTransport,
                               private val stager: PrivateCopyStager) {
    companion object { const val MAX_BYTES = 32L * 1024 * 1024 }
    private fun reject(): Nothing = throw IOException("WebDAV file import rejected")

    fun stage(endpoint: HttpsEndpoint, parent: List<String>, listing: DavListing,
              entry: DavEntry, operationId: UUID, cancelled: () -> Boolean = { false },
              progress: (TransferProgress) -> Unit = {}): PrivateStageReceipt =
        stageInternal(endpoint,parent,listing,entry,operationId,null,cancelled,progress)

    fun stageAuthenticated(endpoint: HttpsEndpoint, parent: List<String>, listing: DavListing,
                           entry: DavEntry, operationId: UUID, credential: DavBasicCredential,
                           cancelled: () -> Boolean = { false },
                           progress: (TransferProgress) -> Unit = {}): PrivateStageReceipt {
        if (!credential.tryClaim()) reject()
        return credential.use {
            stageInternal(endpoint,parent,listing,entry,operationId,it,cancelled,progress)
        }
    }

    private fun stageInternal(endpoint: HttpsEndpoint, parent: List<String>, listing: DavListing,
                              entry: DavEntry, operationId: UUID, credential: DavBasicCredential?,
                              cancelled: () -> Boolean, progress: (TransferProgress) -> Unit): PrivateStageReceipt {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        check()
        if (parent.size >= 32 || !listing.complete || listing.entries.size > 512 || listing.failed !in 0..512 ||
            listing.entries.size + listing.failed > 512 || entry.collection ||
            listing.entries.any { it.name.length > DestinationNamePolicy.MAX_UTF8_BYTES } ||
            listing.entries.none { it === entry } ||
            listing.entries.count { it.resource == entry.resource } != 1 ||
            listing.entries.count { DestinationNamePolicy.key(it.name) == DestinationNamePolicy.key(entry.name) } != 1) reject()
        val tag = entry.strongTag?.takeIf(DavEntityTag::strong) ?: reject()
        val size = entry.bytes ?: reject()
        if (size !in 0..MAX_BYTES) reject()
        val target = endpoint.resource(parent.toList()+entry.name,false) ?: reject()
        if (target != entry.resource || credential != null && !credential.permits(target)) reject()
        val request = DavFileRequest(target,size,credential,tag)
        return stager.stageScopedObserved(operationId,MAX_BYTES,size,cancelled,progress) { consume ->
            try {
                check()
                transport.open(request,cancelled).use { response ->
                    check()
                    if (credential != null && !credential.wasConsumed() ||
                        response.uri != target || response.status != 200 || response.entityTag != tag ||
                        response.contentRange != null ||
                        response.contentEncoding?.equals("identity",true) == false ||
                        response.contentLength?.let { it != size } == true) reject()
                    consume(response::openBody,cancelled)
                    check()
                }
                // A close failure or cancellation after EOF must prevent VERIFIED.
                check()
            } catch (_: StagedCopy.Cancelled) {
                // Do not propagate suppressed transport-close details.
                throw StagedCopy.Cancelled()
            } catch (_: InterruptedIOException) {
                check()
                reject()
            } catch (_: Exception) {
                check()
                reject()
            }
        }
    }
}
