package com.decopa.filerion.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import okhttp3.Response
import java.io.InterruptedIOException
import java.net.Proxy
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import okhttp3.Authenticator
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Test-only candidate: deliberately restricted to loopback, no production import. */
internal class OkHttpDavProbe(private val fixtureTrust: Pair<SSLContext,X509TrustManager>? = null) : DavPropfindTransport, DavFileTransport {
    private fun reject(): Nothing = throw IOException("Candidate WebDAV transport rejected")
    private fun client(uri: URI, method: String, authorization: String?, sent: AtomicBoolean,
                       check: () -> Unit): OkHttpClient {
        val builder = OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
            .cookieJar(CookieJar.NO_COOKIES).authenticator(Authenticator.NONE)
            .proxyAuthenticator(Authenticator.NONE).cache(null)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(5,TimeUnit.SECONDS).readTimeout(5,TimeUnit.SECONDS)
            .writeTimeout(5,TimeUnit.SECONDS).callTimeout(15,TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                check()
                if (!sent.compareAndSet(false,true) || chain.request().method != method ||
                    chain.request().url.toUri() != uri ||
                    chain.request().header("Authorization") != authorization ||
                    chain.request().header("Cookie") != null) reject()
                chain.proceed(chain.request())
            }
        fixtureTrust?.let { builder.sslSocketFactory(it.first.socketFactory,it.second) }
        return builder.build()
    }

    override fun execute(request: DavPropfindRequest, cancelled: () -> Boolean): DavPropfindResponse {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw InterruptedIOException("Candidate cancelled")
        }
        check()
        if (request.uri.scheme != "https" || request.uri.host != "127.0.0.1" ||
            request.uri.rawUserInfo != null || request.uri.rawQuery != null || request.uri.rawFragment != null) reject()
        val authorization = request.takeBasicAuthorization()
        val sent = AtomicBoolean()
        val client = client(request.uri,request.method,authorization,sent,::check)
        try {
            val requestBuilder = Request.Builder().url(request.uri.toASCIIString())
                .header("Depth",request.depth).header("Accept",request.accept)
                .header("Accept-Encoding",request.acceptEncoding).header("Cache-Control","no-store")
                .method(request.method,request.body().toRequestBody(request.contentType.toMediaType()))
            if (authorization != null) requestBuilder.header("Authorization",authorization)
            val req = requestBuilder.build()
            if (req.url.toUri() != request.uri) reject()
            check()
            val call = client.newCall(req)
            call.execute().use { response ->
                check()
                if (!sent.get() || response.priorResponse != null || response.request.url.toUri() != request.uri ||
                    response.code != 207 || response.handshake == null) reject()
                val headers = response.headers
                if (headers.size > 128) reject()
                var units = 0
                for (i in 0 until headers.size) {
                    val value = headers.value(i)
                    units += headers.name(i).length + value.length
                    if (units > 32768 || value.any { it.isISOControl() && it != '\t' }) reject()
                }
                fun header(name: String): String? {
                    val values = headers.values(name)
                    if (values.size > 1 || values.any { it.isBlank() }) reject()
                    return values.singleOrNull()
                }
                if (header("Content-Range") != null) reject()
                val encoding = header("Content-Encoding")
                if (encoding != null && !encoding.equals("identity",true)) reject()
                val length = header("Content-Length")?.let {
                    if (it.length !in 1..19 || it.any { c -> c !in '0'..'9' }) reject()
                    it.toLongOrNull() ?: reject()
                }
                val transfer = header("Transfer-Encoding")
                if (transfer != null && (!transfer.equals("chunked",true) || length != null)) reject()
                if (length != null && length > request.maxResponseBytes) reject()
                val type = header("Content-Type")
                if (type == null || type.length > 256) reject()
                val bound = length?.toInt() ?: request.maxResponseBytes
                val output = ByteArrayOutputStream(minOf(bound,8192))
                val buffer = ByteArray(8192)
                response.body.byteStream().use { stream ->
                    while (true) {
                        check()
                        val want = minOf(buffer.size,bound-output.size()+1)
                        val n = stream.read(buffer,0,want)
                        check()
                        if (n == -1) break
                        if (n <= 0 || n > bound-output.size() || n > want) reject()
                        output.write(buffer,0,n)
                    }
                }
                if (length != null && output.size().toLong() != length) reject()
                check()
                return DavPropfindResponse(request.uri,response.code,type,output.toByteArray())
            }
        } catch (_: InterruptedIOException) {
            check()
            throw InterruptedIOException("Candidate interrupted")
        } catch (_: Exception) {
            check()
            reject()
        } finally {
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }
    }

    override fun open(request: DavFileRequest, cancelled: () -> Boolean): DavFileResponse {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw InterruptedIOException("Candidate cancelled")
        }
        check()
        if (request.uri.scheme != "https" || request.uri.host != "127.0.0.1" ||
            request.uri.rawUserInfo != null || request.uri.rawQuery != null || request.uri.rawFragment != null ||
            request.expectedBytes !in 0..DavFileImporter.MAX_BYTES) reject()
        val authorization = request.takeBasicAuthorization()
        val sent = AtomicBoolean()
        val client = client(request.uri,request.method,authorization,sent,::check)
        var opened: Response? = null
        var transferred = false
        try {
            val builder = Request.Builder().url(request.uri.toASCIIString())
                .header("Accept-Encoding",request.acceptEncoding).header("Cache-Control","no-store").get()
            if (authorization != null) builder.header("Authorization",authorization)
            val req = builder.build()
            if (req.url.toUri() != request.uri) reject()
            check()
            val response = client.newCall(req).execute()
            opened = response
            check()
            if (!sent.get() || response.priorResponse != null || response.request.url.toUri() != request.uri ||
                response.code != 200 || response.handshake == null) reject()
            val headers = response.headers
            if (headers.size > 128) reject()
            var units = 0L
            for (i in 0 until headers.size) {
                val value = headers.value(i)
                units += headers.name(i).length.toLong() + value.length
                if (units > 32768 || value.any { it.isISOControl() && it != '\t' }) reject()
            }
            fun header(name: String): String? {
                val values = headers.values(name)
                if (values.size > 1 || values.any { it.isBlank() }) reject()
                return values.singleOrNull()
            }
            if (header("Content-Range") != null) reject()
            val encoding = header("Content-Encoding")
            if (encoding != null && !encoding.equals("identity",true)) reject()
            val length = header("Content-Length")?.let {
                if (it.length !in 1..19 || it.any { c -> c !in '0'..'9' }) reject()
                it.toLongOrNull() ?: reject()
            }
            val transfer = header("Transfer-Encoding")
            if (transfer != null && (!transfer.equals("chunked",true) || length != null)) reject()
            if (length != null && length != request.expectedBytes) reject()
            val handle = object : DavFileResponse {
                override val uri = request.uri
                override val status = response.code
                override val contentLength = length
                override val contentEncoding = encoding
                override val contentRange: String? = null
                private var consumed = false
                private var closed = false
                override fun openBody(): InputStream {
                    check()
                    if (closed || consumed) reject()
                    consumed = true
                    return response.body.byteStream()
                }
                override fun close() {
                    if (closed) return
                    closed = true
                    try { response.close() }
                    finally {
                        client.connectionPool.evictAll()
                        client.dispatcher.executorService.shutdown()
                    }
                }
            }
            transferred = true
            return handle
        } catch (_: InterruptedIOException) {
            check()
            throw InterruptedIOException("Candidate interrupted")
        } catch (_: Exception) {
            check()
            reject()
        } finally {
            if (!transferred) {
                try { opened?.close() }
                finally {
                    client.connectionPool.evictAll()
                    client.dispatcher.executorService.shutdown()
                }
            }
        }
    }
}
