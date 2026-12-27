package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.IOException
import java.net.URI
import java.net.URL
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection
import org.junit.Assert.*
import org.junit.Test

class BoundedHttpsReaderTest {
    private val endpoint = requireNotNull(HttpsEndpoint.parse("https://nas.example"))
    private class Fake(uri: URI, private val status: Int = 200,
                       private val headers: Map<String?, List<String>> = mapOf("Content-Length" to listOf("3")),
                       private val data: ByteArray = byteArrayOf(1,2,3)) : HttpsURLConnection(uri.toURL()) {
        var disconnected = false
        var openedBody = false
        var closedBody = false
        var settingsChecked = false
        var stream: InputStream? = null
        var responseHook: (() -> Unit)? = null
        var disconnectFailure = false
        override fun connect() = Unit
        override fun disconnect() {
            disconnected = true
            if (disconnectFailure) throw IllegalStateException("private details")
        }
        override fun usingProxy() = false
        override fun getCipherSuite() = "fixture"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
        override fun getResponseCode(): Int {
            check(!instanceFollowRedirects && requestMethod == "GET" && !doOutput && !useCaches)
            check(doInput && !allowUserInteraction && connectTimeout == 5000 && readTimeout == 5000)
            check(getRequestProperty("Accept-Encoding") == "identity")
            check(getRequestProperty("Authorization") == null)
            settingsChecked = true
            responseHook?.invoke()
            return status
        }
        override fun getHeaderFields(): Map<String?, List<String>> = headers
        override fun getInputStream(): InputStream {
            openedBody = true
            return stream ?: object : ByteArrayInputStream(data) {
                override fun close() { closedBody = true; super.close() }
            }
        }
        fun changeUrl() { url = URL("https://other.example/file") }
    }

    private fun reject(expected: HttpsReadFailure, action: () -> Unit) {
        try { action() } catch (e: HttpsReadException) {
            assertEquals(expected, e.reason)
            assertEquals(expected.name, e.message)
            assertNull(e.cause)
            return
        }
        fail("Expected $expected")
    }
    private fun reader(fake: Fake) = BoundedHttpsReader({ fake })
    private fun fake(status: Int = 200, headers: Map<out String?, List<String>> = mapOf("Content-Length" to listOf("3")),
                     data: ByteArray = byteArrayOf(1,2,3)): Fake {
        val fields = LinkedHashMap<String?, List<String>>()
        fields.putAll(headers)
        return Fake(requireNotNull(endpoint.resource(listOf("file"),false)),status,fields,data)
    }

    @Test fun exactResponseAndConnectionSettings() {
        val f = fake(headers=mapOf("content-length" to listOf("3"),"Content-Type" to listOf("text/plain")))
        val result = reader(f).get(endpoint,listOf("file"))
        assertArrayEquals(byteArrayOf(1,2,3),result.body)
        assertEquals("text/plain",result.contentType)
        assertTrue(f.settingsChecked && f.closedBody && f.disconnected)
    }
    @Test fun redirectsAndOtherStatusesNeverOpenBody() {
        for (code in listOf(301,302,303,304,307,308,401,403,404,429,500,206)) {
            val f = fake(code)
            reject(if (code in 300..399) HttpsReadFailure.REDIRECT else HttpsReadFailure.STATUS) {
                reader(f).get(endpoint,listOf("file"))
            }
            assertFalse(f.openedBody)
            assertTrue(f.disconnected)
        }
    }
    @Test fun wrongConnectionOriginIsRejectedBeforeResponse() {
        val f = fake()
        f.changeUrl()
        reject(HttpsReadFailure.INVALID_REQUEST) { reader(f).get(endpoint,listOf("file")) }
        assertFalse(f.settingsChecked)
        assertFalse(f.openedBody)
        assertTrue(f.disconnected)
    }
    @Test fun unexpectedRangeAndMalformedHeaderNameAreRejected() {
        for (h in listOf(mapOf("Content-Range" to listOf("bytes 0-2/10")),
            mapOf("Invalid Header" to listOf("x")),mapOf("X-Value" to listOf("a\u007fb")))) {
            val f = fake(headers=h)
            reject(HttpsReadFailure.METADATA) { reader(f).get(endpoint,listOf("file")) }
            assertFalse(f.openedBody)
        }
    }
    @Test fun cleanupFailureIsRedactedAndNeverReturnsSuccess() {
        val f = fake()
        f.disconnectFailure = true
        reject(HttpsReadFailure.TRANSPORT) { reader(f).get(endpoint,listOf("file")) }
        assertTrue(f.closedBody && f.disconnected)
    }
    @Test fun changedResponseUrlRejected() {
        val f = fake()
        f.responseHook = { f.changeUrl() }
        reject(HttpsReadFailure.REDIRECT) { reader(f).get(endpoint,listOf("file")) }
        assertFalse(f.openedBody)
        assertTrue(f.disconnected)
    }
    @Test fun compressedOrAmbiguousHeadersRejected() {
        for (h in listOf(mapOf("Content-Encoding" to listOf("gzip")),
            mapOf("Content-Length" to listOf("3","3")),
            mapOf("Content-Length" to listOf("3"),"content-length" to listOf("3")),
            mapOf("Content-Length" to listOf("3"),"Transfer-Encoding" to listOf("chunked")),
            mapOf("Transfer-Encoding" to listOf("gzip, chunked")),
            mapOf("Content-Length" to listOf("3, 3")))) {
            val f = fake(headers=h)
            reject(HttpsReadFailure.METADATA) { reader(f).get(endpoint,listOf("file")) }
            assertFalse(f.openedBody)
            assertTrue(f.disconnected)
        }
    }
    @Test fun oversizedAndMalformedLengthRejectedBeforeOpening() {
        for (value in listOf("-1","+3","a","999999999999999999999")) {
            val f = fake(headers=mapOf("Content-Length" to listOf(value)))
            reject(HttpsReadFailure.METADATA) { reader(f).get(endpoint,listOf("file")) }
            assertFalse(f.openedBody)
        }
        val f = fake(headers=mapOf("Content-Length" to listOf((BoundedHttpsReader.MAX_BODY+1).toString())))
        reject(HttpsReadFailure.BODY_LIMIT) { reader(f).get(endpoint,listOf("file")) }
        assertFalse(f.openedBody)
    }
    @Test fun unknownLengthAndChunkedUseActualByteCap() {
        val good = fake(headers=mapOf("Transfer-Encoding" to listOf("chunked")),data=ByteArray(BoundedHttpsReader.MAX_BODY))
        assertEquals(BoundedHttpsReader.MAX_BODY,reader(good).get(endpoint,listOf("file")).body.size)
        val bad = fake(headers=emptyMap(),data=ByteArray(BoundedHttpsReader.MAX_BODY+1))
        reject(HttpsReadFailure.BODY_LIMIT) { reader(bad).get(endpoint,listOf("file")) }
        assertTrue(bad.closedBody && bad.disconnected)
    }
    @Test fun shortAndLongDeclaredBodiesFail() {
        for (length in listOf("2","4")) {
            val f = fake(headers=mapOf("Content-Length" to listOf(length)))
            reject(HttpsReadFailure.BODY_LENGTH) { reader(f).get(endpoint,listOf("file")) }
            assertTrue(f.closedBody && f.disconnected)
        }
    }
    @Test fun emptyBodyIsValid() {
        val f = fake(headers=mapOf("Content-Length" to listOf("0")),data=byteArrayOf())
        assertEquals(0,reader(f).get(endpoint,listOf("file")).body.size)
    }
    @Test fun cancellationAndInvalidPathDoNotOpenConnection() {
        val reader = BoundedHttpsReader({ error("Must not open") })
        reject(HttpsReadFailure.CANCELLED) { reader.get(endpoint,listOf("file"),cancelled={true}) }
        reject(HttpsReadFailure.INVALID_REQUEST) { reader.get(endpoint,listOf("..")) }
    }
    @Test fun deadlineAfterResponseAndCancellationDuringReadDiscardResult() {
        val f = fake()
        var now = 0L
        f.responseHook = { now = 15_000_000_000L }
        reject(HttpsReadFailure.TIME_LIMIT) { BoundedHttpsReader({f},{now}).get(endpoint,listOf("file")) }
        assertFalse(f.openedBody)
        assertTrue(f.disconnected)
        val g = fake()
        var cancelled = false
        g.stream = object : ByteArrayInputStream(byteArrayOf(1,2,3)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = super.read(b,off,len)
                cancelled = true
                return n
            }
        }
        reject(HttpsReadFailure.CANCELLED) { reader(g).get(endpoint,listOf("file"),cancelled={cancelled}) }
        assertTrue(g.disconnected)
    }
    @Test fun metadataBoundsAndControlInjection() {
        for (h in listOf((0..128).associate { "X-$it" to listOf("x") },
            mapOf("X-Large" to listOf("x".repeat(32769))),
            mapOf("Content-Type" to listOf("text/plain\r\nX: injected")))) {
            val f = fake(headers=h)
            reject(HttpsReadFailure.METADATA) { reader(f).get(endpoint,listOf("file")) }
            assertFalse(f.openedBody)
        }
    }
    @Test fun emptyHeaderValueListAndOversizedNameAreRejected() {
        for (headers in listOf(mapOf("Content-Length" to emptyList<String>()),
            mapOf("X".repeat(32769) to listOf("x")))) {
            val f = fake(headers=headers)
            reject(HttpsReadFailure.METADATA) { reader(f).get(endpoint,listOf("file")) }
            assertFalse(f.openedBody)
            assertTrue(f.disconnected)
        }
    }
    @Test fun transportErrorsAreRedactedAndConnectionClosed() {
        val f = fake()
        f.stream = object : InputStream() { override fun read(): Int = throw IOException("secret URL") }
        reject(HttpsReadFailure.TRANSPORT) { reader(f).get(endpoint,listOf("file")) }
        assertTrue(f.disconnected)
        reject(HttpsReadFailure.TRANSPORT) {
            BoundedHttpsReader({ throw IOException("secret") }).get(endpoint,listOf("file"))
        }
    }
}
