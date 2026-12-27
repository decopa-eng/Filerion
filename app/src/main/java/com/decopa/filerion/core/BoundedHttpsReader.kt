package com.decopa.filerion.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.CookieHandler
import java.net.Proxy
import java.net.URI
import javax.net.ssl.HttpsURLConnection

internal enum class HttpsReadFailure {
    INVALID_REQUEST, CANCELLED, TIME_LIMIT, REDIRECT, STATUS,
    METADATA, BODY_LIMIT, BODY_LENGTH, TRANSPORT
}
internal class HttpsReadException(val reason: HttpsReadFailure) : IOException(reason.name)
internal class HttpsReadResult(val body: ByteArray, val contentType: String?)

/** Unwired first transport slice: unauthenticated GET only, no UI or manifest permission.
 * Uses platform TLS defaults without custom trust/hostname overrides.
 * Trusted process must not install global authentication, cookie or TLS overrides.
 * Limits apply to application-visible response bytes/headers, not wire traffic.
 */
internal class BoundedHttpsReader(
    private val open: (URI) -> HttpsURLConnection = { uri ->
        if (CookieHandler.getDefault() != null) throw HttpsReadException(HttpsReadFailure.TRANSPORT)
        uri.toURL().openConnection(Proxy.NO_PROXY) as HttpsURLConnection
    },
    private val nanoTime: () -> Long = System::nanoTime
) {
    companion object {
        const val MAX_BODY = 1024 * 1024
        private const val IO_TIMEOUT_MS = 5000
        private const val TOTAL_NS = 15_000_000_000L
        private const val MAX_HEADERS = 128
        private const val MAX_HEADER_UNITS = 32768
        private val FIELD_NAME = Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")
    }
    private fun reject(reason: HttpsReadFailure): Nothing = throw HttpsReadException(reason)

    private fun header(headers: Map<String?, List<String>>, name: String): String? {
        val values = headers.entries.filter { it.key.equals(name, ignoreCase = true) }.flatMap { it.value }
        if (values.size > 1) reject(HttpsReadFailure.METADATA)
        return values.singleOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (values.isNotEmpty()) reject(HttpsReadFailure.METADATA) else null
    }

    private fun validateHeaders(headers: Map<String?, List<String>>) {
        if (headers.size > MAX_HEADERS) reject(HttpsReadFailure.METADATA)
        var units = 0L
        var fields = 0L
        for ((key, values) in headers) {
            units += key?.length ?: 0
            fields += values.size
            if (fields > MAX_HEADERS || units > MAX_HEADER_UNITS || values.isEmpty())
                reject(HttpsReadFailure.METADATA)
            if (key != null && !FIELD_NAME.matches(key)) reject(HttpsReadFailure.METADATA)
            for (value in values) {
                units += value.length
                if (units > MAX_HEADER_UNITS ||
                    value.any { (it.isISOControl() && it != '\t') })
                    reject(HttpsReadFailure.METADATA)
            }
        }
    }

    fun get(endpoint: HttpsEndpoint, components: List<String>, collection: Boolean = false,
            cancelled: () -> Boolean = { false }): HttpsReadResult {
        val uri = endpoint.resource(components, collection) ?: reject(HttpsReadFailure.INVALID_REQUEST)
        val start = nanoTime()
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) reject(HttpsReadFailure.CANCELLED)
            if (nanoTime() - start >= TOTAL_NS) reject(HttpsReadFailure.TIME_LIMIT)
        }
        check()
        var connection: HttpsURLConnection? = null
        try {
            val c = open(uri)
            connection = c
            check()
            if (c.url.toURI() != uri) reject(HttpsReadFailure.INVALID_REQUEST)
            c.instanceFollowRedirects = false
            c.requestMethod = "GET"
            c.doInput = true
            c.doOutput = false
            c.useCaches = false
            c.allowUserInteraction = false
            c.connectTimeout = IO_TIMEOUT_MS
            c.readTimeout = IO_TIMEOUT_MS
            c.setRequestProperty("Accept-Encoding", "identity")
            c.setRequestProperty("Cache-Control", "no-store")
            val status = c.responseCode
            check()
            if (status in 300..399 || c.url.toURI() != uri) reject(HttpsReadFailure.REDIRECT)
            if (status != 200) reject(HttpsReadFailure.STATUS)
            val headers: Map<String?, List<String>> = c.headerFields
            validateHeaders(headers)
            if (headers.keys.any { it.equals("Content-Range", ignoreCase = true) })
                reject(HttpsReadFailure.METADATA)
            val encoding = header(headers, "Content-Encoding")
            if (encoding != null && !encoding.equals("identity", true)) reject(HttpsReadFailure.METADATA)
            val length = header(headers, "Content-Length")?.let {
                if (it.length > 19 || it.any { ch -> ch !in '0'..'9' }) reject(HttpsReadFailure.METADATA)
                it.toLongOrNull() ?: reject(HttpsReadFailure.METADATA)
            }
            val transfer = header(headers, "Transfer-Encoding")
            if (transfer != null && (!transfer.equals("chunked", true) || length != null))
                reject(HttpsReadFailure.METADATA)
            if (length != null && length > MAX_BODY) reject(HttpsReadFailure.BODY_LIMIT)
            val type = header(headers, "Content-Type")
            if (type != null && type.length > 256) reject(HttpsReadFailure.METADATA)
            val bound = length?.toInt() ?: MAX_BODY
            val result = ByteArrayOutputStream(minOf(bound, 8192))
            val buffer = ByteArray(8192)
            check()
            c.inputStream.use { stream ->
                while (true) {
                    check()
                    val requested = minOf(buffer.size, bound - result.size() + 1)
                    val n = stream.read(buffer, 0, requested)
                    check()
                    if (n == -1) break
                    if (n <= 0 || n > requested) reject(HttpsReadFailure.TRANSPORT)
                    if (n > bound - result.size())
                        reject(if (length == null) HttpsReadFailure.BODY_LIMIT else HttpsReadFailure.BODY_LENGTH)
                    result.write(buffer, 0, n)
                }
            }
            if (length != null && result.size().toLong() != length) reject(HttpsReadFailure.BODY_LENGTH)
            check()
            return HttpsReadResult(result.toByteArray(), type)
        } catch (e: HttpsReadException) {
            throw e
        } catch (_: InterruptedIOException) {
            check()
            reject(HttpsReadFailure.TIME_LIMIT)
        } catch (_: Exception) {
            check()
            // No server URL, headers, response text or underlying exception in the error.
            reject(HttpsReadFailure.TRANSPORT)
        } finally {
            try { connection?.disconnect() }
            catch (_: RuntimeException) { reject(HttpsReadFailure.TRANSPORT) }
        }
    }
}
