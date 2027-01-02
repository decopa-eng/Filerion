package com.decopa.filerion.core

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.Proxy
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.Locale
import javax.net.ssl.SNIHostName
import javax.net.ssl.SNIServerName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Direct, read-only HTTP/1.1 WebDAV transport over platform-trusted TLS.
 * No proxy, cookie jar, authenticator, redirects, retries, ambient credentials,
 * global TLS changes, mutation verbs or connection reuse. Inject a fixture socket
 * factory only in host tests; production must use the default platform factory.
 *
 * Bounds application-visible headers/body, connect time and read waits. DNS resolution
 * and socket writes are not strictly bounded by this API.
 */
internal class PlatformDavTransport(
    private val socketFactory: SSLSocketFactory =
        SSLSocketFactory.getDefault() as SSLSocketFactory,
    private val nanoTime: () -> Long = System::nanoTime
) : DavPropfindTransport, DavFileTransport {

    companion object {
        private const val IO_TIMEOUT_MS = 5_000
        private const val TOTAL_TIMEOUT_NS = 15_000_000_000L
        private const val MAX_HEADER_FIELDS = 128
        private const val MAX_HEADER_BYTES = 32 * 1024
        private const val MAX_LINE_BYTES = 8 * 1024
        private const val MAX_CHUNKS = 65_536
        private val TOKEN = Regex("[!#$%&'*+.^_\\x60|~0-9A-Za-z-]+")
        private val STATUS = Regex("HTTP/1\\.1 ([0-9]{3})(?: [\\x20-\\x7e]*)?")
        private val HEX = Regex("[0-9A-Fa-f]{1,16}")
        private val AUTH = Regex("Basic [A-Za-z0-9+/]+={0,2}")
    }

    private fun reject(): Nothing = throw IOException("WebDAV transport rejected")

    private sealed interface Framing {
        data class Fixed(val length: Long) : Framing
        data object Chunked : Framing
        data object UntilEof : Framing
    }

    private class HeaderBudget {
        var bytes = 0
        var fields = 0
    }

    private data class Wire(
        val socket: SSLSocket, val input: BufferedInputStream, val status: Int,
        val headers: Map<String,String>, val framing: Framing, val check: () -> Unit
    ) {
        fun body(limit: Long): BodyStream = BodyStream(input,framing,limit,check) { socket.close() }
        fun close() = socket.close()
    }

    private class BodyStream(
        private val input: InputStream, private val framing: Framing, private val limit: Long,
        private val check: () -> Unit, private val closeSource: () -> Unit
    ) : InputStream() {
        private var total = 0L
        private var remaining = (framing as? Framing.Fixed)?.length ?: 0L
        private var chunkRemaining = 0L
        private var chunks = 0
        private var needChunkTerminator = false
        private var done = false
        private var closed = false

        private fun byte(): Int {
            check()
            val value = input.read()
            check()
            if (value < 0) throw EOFException("WebDAV body ended unexpectedly")
            return value
        }

        private fun line(max: Int): String {
            val out = ByteArrayOutputStream()
            while (true) {
                val value = byte()
                if (value == 13) {
                    if (byte() != 10) throw IOException("Invalid WebDAV framing")
                    return out.toString(StandardCharsets.US_ASCII.name())
                }
                if (value == 10 || value > 126 || value < 32) throw IOException("Invalid WebDAV framing")
                if (out.size() >= max) throw IOException("WebDAV framing limit")
                out.write(value)
            }
        }

        private fun prepareChunk() {
            if (needChunkTerminator) {
                if (byte() != 13 || byte() != 10) throw IOException("Invalid WebDAV chunk")
                needChunkTerminator = false
            }
            val sizeText = line(32)
            if (!HEX.matches(sizeText) || ++chunks > MAX_CHUNKS) throw IOException("Invalid WebDAV chunk")
            val size = sizeText.toLongOrNull(16) ?: throw IOException("Invalid WebDAV chunk")
            if (size == 0L) {
                // Trailer fields are unnecessary for this read-only contract.
                if (line(MAX_LINE_BYTES).isNotEmpty()) throw IOException("Unsupported WebDAV trailer")
                done = true
                return
            }
            if (size > limit-total) throw IOException("WebDAV body limit")
            chunkRemaining = size
        }

        override fun read(): Int {
            val one = ByteArray(1)
            val count = read(one,0,1)
            return if (count < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (offset < 0 || length < 0 || length > buffer.size-offset) throw IndexOutOfBoundsException()
            if (closed) throw IOException("WebDAV body closed")
            if (length == 0) return 0
            check()
            if (done) return -1
            val count = when (framing) {
                is Framing.Fixed -> {
                    if (remaining == 0L) { done = true; return -1 }
                    val requested = minOf(length.toLong(),remaining).toInt()
                    val n = input.read(buffer,offset,requested)
                    check()
                    if (n < 0) throw EOFException("Truncated WebDAV body")
                    if (n == 0) throw IOException("Invalid WebDAV stream progress")
                    remaining -= n.toLong()
                    n
                }
                Framing.Chunked -> {
                    if (chunkRemaining == 0L) {
                        prepareChunk()
                        if (done) return -1
                    }
                    val requested = minOf(length.toLong(),chunkRemaining).toInt()
                    val n = input.read(buffer,offset,requested)
                    check()
                    if (n < 0) throw EOFException("Truncated WebDAV chunk")
                    if (n == 0) throw IOException("Invalid WebDAV stream progress")
                    chunkRemaining -= n.toLong()
                    if (chunkRemaining == 0L) needChunkTerminator = true
                    n
                }
                Framing.UntilEof -> {
                    val requested = minOf(length.toLong(),limit-total+1L).coerceAtLeast(1L).toInt()
                    val n = input.read(buffer,offset,requested)
                    check()
                    if (n < 0) { done = true; return -1 }
                    if (n == 0) throw IOException("Invalid WebDAV stream progress")
                    if (n.toLong() > limit-total) throw IOException("WebDAV body limit")
                    n
                }
            }
            total += count.toLong()
            if (total > limit) throw IOException("WebDAV body limit")
            return count
        }

        override fun close() {
            if (closed) return
            closed = true
            closeSource()
        }
    }

    private fun checkUri(uri: URI, method: String) {
        if (method !in setOf("GET","PROPFIND") || uri.scheme != "https" ||
            uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null ||
            uri.toString().length > 8192) reject()
        val authority = uri.rawAuthority ?: reject()
        val endpoint = HttpsEndpoint.parse("https://$authority") ?: reject()
        val path = uri.path ?: reject()
        val collection = method == "PROPFIND"
        if (!path.startsWith("/") || path.endsWith("/") != collection) reject()
        val relative = path.removePrefix("/").let { if (collection) it.removeSuffix("/") else it }
        val components = if (relative.isEmpty()) emptyList() else relative.split('/')
        val canonical = endpoint.resource(components,collection) ?: reject()
        // Reject encoded separators, dot segments, ambiguous authority and noncanonical encoding.
        if (canonical.toASCIIString() != uri.toString()) reject()
    }

    private fun exchange(uri: URI, method: String, body: ByteArray,
                         authorization: () -> String?, cancelled: () -> Boolean,
                         ifMatch: String? = null): Wire {
        checkUri(uri,method)
        if (method == "GET" && !DavEntityTag.strong(ifMatch) || method != "GET" && ifMatch != null) reject()
        val started = nanoTime()
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted)
                throw InterruptedIOException("WebDAV operation cancelled")
            if (nanoTime()-started >= TOTAL_TIMEOUT_NS)
                throw InterruptedIOException("WebDAV operation timed out")
        }
        var tcpSocket: Socket? = null
        var socket: SSLSocket? = null
        try {
            check()
            val port = if (uri.port == -1) 443 else uri.port
            val tcp = Socket(Proxy.NO_PROXY)
            tcpSocket = tcp
            tcp.tcpNoDelay = true
            tcp.keepAlive = false
            tcp.soTimeout = IO_TIMEOUT_MS
            tcp.connect(InetSocketAddress(uri.host,port),IO_TIMEOUT_MS)
            // The layered overload binds the TLS peerHost to the exact DNS/IP
            // authority; endpoint identification must not depend on a null peer host.
            val created = socketFactory.createSocket(tcp,uri.host,port,true) as? SSLSocket ?: reject()
            socket = created
            tcpSocket = null
            created.soTimeout = IO_TIMEOUT_MS
            val parameters = created.sslParameters
            parameters.endpointIdentificationAlgorithm = "HTTPS"
            val protocols = created.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }
            if (protocols.isEmpty()) reject()
            parameters.protocols = protocols.toTypedArray()
            if (!uri.host.matches(Regex("[0-9.]+"))) parameters.serverNames = mutableListOf<SNIServerName>(SNIHostName(uri.host))
            created.sslParameters = parameters
            check()
            created.startHandshake()
            check()
            val session = created.session
            if (!session.isValid || session.protocol !in setOf("TLSv1.2","TLSv1.3") ||
                session.peerCertificates.isEmpty()) reject()

            // Credentials are materialized only after TLS and hostname validation.
            val auth = authorization()
            if (auth != null && !AUTH.matches(auth)) reject()
            val target = uri.rawPath.ifEmpty { "/" }
            val host = uri.host + if (port == 443) "" else ":$port"
            val headers = StringBuilder()
                .append(method).append(' ').append(target).append(" HTTP/1.1\r\n")
                .append("Host: ").append(host).append("\r\n")
                .append("Connection: close\r\n")
                .append("Accept-Encoding: identity\r\n")
                .append("Cache-Control: no-store\r\n")
            if (ifMatch != null) headers.append("If-Match: ").append(ifMatch).append("\r\n")
            if (method == "PROPFIND") {
                headers.append("Depth: 1\r\n")
                    .append("Accept: application/xml, text/xml\r\n")
                    .append("Content-Type: application/xml; charset=UTF-8\r\n")
                    .append("Content-Length: ").append(body.size).append("\r\n")
            }
            // Keep the authorization value out of the shared header builder and
            // erase its temporary encoded bytes even on cancellation or write failure.
            // The immutable Basic value and TLS implementation copies cannot be erased.
            val headerBytes = headers.toString().toByteArray(StandardCharsets.US_ASCII)
            val authPrefix = "Authorization: ".toByteArray(StandardCharsets.US_ASCII)
            val terminator = byteArrayOf(13,10)
            val authBytes = auth?.toByteArray(StandardCharsets.US_ASCII)
            try {
                val authSize = if (authBytes == null) 0 else authPrefix.size + authBytes.size + terminator.size
                if (headerBytes.size + authSize + terminator.size > MAX_HEADER_BYTES) reject()
                check()
                val output = created.outputStream
                output.write(headerBytes)
                if (authBytes != null) {
                    output.write(authPrefix)
                    output.write(authBytes)
                    output.write(terminator)
                }
                output.write(terminator)
                if (body.isNotEmpty()) output.write(body)
                output.flush()
                check()
            } finally {
                authBytes?.fill(0)
            }

            val input = BufferedInputStream(created.inputStream)
            val budget = HeaderBudget()
            val statusLine = readLine(input,::check,MAX_LINE_BYTES,budget)
            val statusMatch = STATUS.matchEntire(statusLine) ?: reject()
            val status = statusMatch.groupValues[1].toInt()
            if (status !in 200..299) reject()
            val responseHeaders = LinkedHashMap<String,String>()
            while (true) {
                val line = readLine(input,::check,MAX_LINE_BYTES,budget)
                if (line.isEmpty()) break
                if (++budget.fields > MAX_HEADER_FIELDS) reject()
                val colon = line.indexOf(':')
                if (colon <= 0) reject()
                val name = line.substring(0,colon)
                if (!TOKEN.matches(name)) reject()
                val value = line.substring(colon+1).trim(' ','\t')
                if (value.isEmpty() || value.any { it.isISOControl() && it != '\t' }) reject()
                if (responseHeaders.put(name.lowercase(Locale.ROOT),value) != null) reject()
            }
            if (responseHeaders.containsKey("content-range") ||
                responseHeaders.containsKey("trailer")) reject()
            val encoding = responseHeaders["content-encoding"]
            if (encoding != null && !encoding.equals("identity",true)) reject()
            val length = responseHeaders["content-length"]?.let {
                if (it.length !in 1..19 || it.any { c -> c !in '0'..'9' }) reject()
                it.toLongOrNull() ?: reject()
            }
            val transfer = responseHeaders["transfer-encoding"]
            if (transfer != null && (!transfer.equals("chunked",true) || length != null)) reject()
            val framing = when {
                transfer != null -> Framing.Chunked
                length != null -> Framing.Fixed(length)
                else -> Framing.UntilEof
            }
            return Wire(created,input,status,responseHeaders,framing,::check)
        } catch (_: InterruptedIOException) {
            try { socket?.close() } catch (_: Exception) {}
            try { tcpSocket?.close() } catch (_: Exception) {}
            throw InterruptedIOException("WebDAV operation interrupted")
        } catch (e: Exception) {
            try { socket?.close() } catch (_: Exception) {}
            try { tcpSocket?.close() } catch (_: Exception) {}
            throw IOException("WebDAV transport failed")
        }
    }

    private fun readLine(input: InputStream, check: () -> Unit, max: Int,
                         budget: HeaderBudget): String {
        val out = ByteArrayOutputStream()
        while (true) {
            check()
            val value = input.read()
            check()
            if (value < 0) throw EOFException("WebDAV headers ended unexpectedly")
            if (++budget.bytes > MAX_HEADER_BYTES) reject()
            if (value == 13) {
                check()
                val lf = input.read()
                check()
                if (lf != 10 || ++budget.bytes > MAX_HEADER_BYTES) reject()
                return out.toString(StandardCharsets.US_ASCII.name())
            }
            if (value == 10 || value > 126 || value < 32) reject()
            if (out.size() >= max) reject()
            out.write(value)
        }
    }

    private fun readBody(wire: Wire, limit: Long): ByteArray {
        val output = ByteArrayOutputStream()
        wire.body(limit).use { stream ->
            val buffer = ByteArray(8192)
            while (true) {
                wire.check()
                val n = stream.read(buffer)
                wire.check()
                if (n < 0) break
                output.write(buffer,0,n)
            }
        }
        wire.check()
        return output.toByteArray()
    }

    override fun execute(request: DavPropfindRequest,
                         cancelled: () -> Boolean): DavPropfindResponse {
        val wire = exchange(request.uri,request.method,request.body(),
            request::takeBasicAuthorization,cancelled)
        try {
            if (wire.status != 207) reject()
            val length = (wire.framing as? Framing.Fixed)?.length
            if (length != null && length > request.maxResponseBytes) reject()
            val type = wire.headers["content-type"] ?: reject()
            if (type.length > 256) reject()
            val body = readBody(wire,request.maxResponseBytes.toLong())
            return DavPropfindResponse(request.uri,wire.status,type,body)
        } finally {
            wire.close()
        }
    }

    override fun open(request: DavFileRequest, cancelled: () -> Boolean): DavFileResponse {
        if (request.expectedBytes !in 0..DavFileImporter.MAX_BYTES) reject()
        val wire = exchange(request.uri,request.method,ByteArray(0),
            request::takeBasicAuthorization,cancelled,request.ifMatch)
        try {
            if (wire.status != 200 || wire.headers["etag"] != request.ifMatch) reject()
            val length = (wire.framing as? Framing.Fixed)?.length
            if (length != null && (length > DavFileImporter.MAX_BYTES || length != request.expectedBytes))
                reject()
            return object : DavFileResponse {
                private var body: BodyStream? = null
                private var consumed = false
                private var closed = false
                override val uri: URI = request.uri
                override val status: Int = wire.status
                override val contentLength: Long? = length
                override val contentEncoding: String? = wire.headers["content-encoding"]
                override val contentRange: String? = wire.headers["content-range"]
                override val entityTag: String? = wire.headers["etag"]

                override fun openBody(): InputStream {
                    if (closed || consumed) reject()
                    wire.check()
                    consumed = true
                    return wire.body(request.expectedBytes).also { body = it }
                }
                override fun close() {
                    if (closed) return
                    closed = true
                    val opened = body
                    try { opened?.close() } finally { wire.close() }
                }
            }
        } catch (e: Exception) {
            try { wire.close() } catch (_: Exception) {}
            if (e is InterruptedIOException) throw e
            throw IOException("WebDAV transport failed")
        }
    }
}
