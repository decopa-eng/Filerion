package com.decopa.filerion.core

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetAddress
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Host-only TLS loopback fixture. It never reaches an external address or changes global TLS state. */
class PlatformDavTransportTest {
    @get:Rule val temp = TemporaryFolder()

    private data class Material(val server: SSLContext, val client: SSLContext)
    private class Server(context: SSLContext, private val response: ByteArray,
                         private val method: String, private val authorization: String? = null,
                         private val expectedBody: ByteArray? = null) : AutoCloseable {
        private val listener = context.serverSocketFactory.createServerSocket(
            0,1,InetAddress.getByAddress(byteArrayOf(127,0,0,1))) as SSLServerSocket
        private val failure = java.util.concurrent.atomic.AtomicReference<Throwable?>()
        private val finished = java.util.concurrent.CountDownLatch(1)
        val requests = AtomicInteger()
        val headerBytes = AtomicInteger()
        val port = listener.localPort
        private val thread = Thread({
            try {
                listener.soTimeout = 10_000
                (listener.accept() as SSLSocket).use { peer ->
                    peer.soTimeout = 5_000
                    peer.startHandshake()
                    val input = BufferedInputStream(peer.inputStream)
                    val header = ByteArrayOutputStream()
                    while (header.size() < 8192 && !header.toString(StandardCharsets.US_ASCII.name()).endsWith("\r\n\r\n")) {
                        val value = input.read()
                        if (value < 0) throw EOFException("Request ended")
                        headerBytes.incrementAndGet()
                        header.write(value)
                    }
                    val text = header.toString(StandardCharsets.US_ASCII.name())
                    check(text.endsWith("\r\n\r\n")) { "request terminator" }
                    val target = if (method == "PROPFIND") "/root/" else "/root/a"
                    check(text.substringBefore("\r\n") == "$method $target HTTP/1.1") { "request line" }
                    val fields = text.split("\r\n").drop(1).filter { it.contains(':') }
                        .associate { it.substringBefore(':').lowercase(java.util.Locale.ROOT) to it.substringAfter(':').trim() }
                    check(fields["host"] == "127.0.0.1:$port") { "Host header" }
                    check(fields["connection"] == "close" && fields["accept-encoding"] == "identity") { "connection or encoding header" }
                    check(fields["cache-control"] == "no-store") { "cache header" }
                    check(fields["authorization"] == authorization && "cookie" !in fields) { "authorization or cookie header" }
                    check("range" !in fields && "transfer-encoding" !in fields) { "unexpected request framing" }
                    if (method == "PROPFIND") {
                        check(fields["depth"] == "1") { "Depth header" }
                        check(fields["content-type"] == "application/xml; charset=UTF-8") { "PROPFIND content type" }
                        val size = requireNotNull(fields["content-length"]).toInt()
                        val actual = input.readNBytes(size)
                        check(actual.size == size && expectedBody != null && actual.contentEquals(expectedBody)) { "PROPFIND request body" }
                    } else {
                        check("depth" !in fields && "content-length" !in fields)
                        check(fields["if-match"] == "\"v1\"") { "If-Match header" }
                    }
                    requests.incrementAndGet()
                    peer.outputStream.write(response)
                    peer.outputStream.flush()
                }
            } catch (t: Throwable) {
                if (requests.get() == 0 || t !is IOException) failure.set(t)
            } finally { finished.countDown() }
        },"filerion-platform-dav-fixture").apply { isDaemon = true; start() }

        fun endpoint() = requireNotNull(HttpsEndpoint.parse("https://127.0.0.1:$port"))
        fun requireRequest() {
            check(finished.await(7,TimeUnit.SECONDS)) { "TLS fixture did not finish" }
            failure.get()?.let { throw AssertionError("TLS fixture failed",it) }
            assertEquals(1,requests.get())
        }
        fun noRequest() {
            check(finished.await(7,TimeUnit.SECONDS)) { "TLS fixture did not finish" }
            assertEquals(0,requests.get())
            assertEquals(0,headerBytes.get())
        }
        fun diagnostic(): String {
            finished.await(7,TimeUnit.SECONDS)
            val error = failure.get()
            return "requests=${requests.get()}, serverFailure=${error?.javaClass?.simpleName}:${error?.message}"
        }
        override fun close() {
            try { listener.close() } catch (_: Exception) {}
            thread.join(2_000)
        }
    }

    private val valid by lazy { material(temp.root.toPath().resolve("valid"),false) }
    private val wrongHost by lazy { material(temp.root.toPath().resolve("wrong"),true) }

    private fun material(folder: Path, wrong: Boolean): Material {
            Files.createDirectories(folder)
            val store = folder.resolve("fixture.p12")
            val log = folder.resolve("keytool.log")
            val exe = if (System.getProperty("os.name")?.startsWith("Windows",true) == true) "keytool.exe" else "keytool"
            val keytool = Path.of(System.getProperty("java.home"),"bin",exe).toString()
            val password = "fixture-only"
            val san = if (wrong) "dns:wrong.invalid" else "ip:127.0.0.1"
            val process = ProcessBuilder(keytool,"-genkeypair","-alias","fixture","-keyalg","RSA",
                "-keysize","2048","-validity","2","-dname","CN=fixture.invalid","-ext","SAN=$san",
                "-storetype","PKCS12","-keystore",store.toString(),"-storepass",password,
                "-keypass",password,"-noprompt").redirectErrorStream(true).redirectOutput(log.toFile()).start()
            try {
                check(process.waitFor(30,TimeUnit.SECONDS)) { "keytool timeout" }
                check(process.exitValue() == 0) { "keytool failed" }
            } finally {
                if (process.isAlive) {
                    process.destroyForcibly()
                    process.waitFor(5,TimeUnit.SECONDS)
                }
            }
            val keys = KeyStore.getInstance("PKCS12")
            Files.newInputStream(store).use { keys.load(it,password.toCharArray()) }
            val km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            km.init(keys,password.toCharArray())
            val trust = KeyStore.getInstance("PKCS12").apply {
                load(null,null)
                setCertificateEntry("fixture",keys.getCertificate("fixture"))
            }
            val tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            tm.init(trust)
            return Material(SSLContext.getInstance("TLS").apply { init(km.keyManagers,null,null) },
                SSLContext.getInstance("TLS").apply { init(null,tm.trustManagers,null) })
        }

    private val xml = """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/root/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response><d:response><d:href>/root/a</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>3</d:getcontentlength><d:getetag>"v1"</d:getetag></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>""".toByteArray()
    private fun reply(status: String = "200 OK", headers: String, body: ByteArray,
                      tag: String? = "\"v1\""): ByteArray =
        ("HTTP/1.1 $status\r\n$headers"+(if (status == "200 OK" && tag != null) "\r\nETag: $tag" else "")+"\r\n\r\n")
            .toByteArray(StandardCharsets.US_ASCII)+body
    private fun propReply() = reply("207 Multi-Status",
        "Content-Type: application/xml\r\nContent-Length: ${xml.size}\r\nConnection: close",xml)
    private fun transport() = PlatformDavTransport(valid.client.socketFactory as SSLSocketFactory)
    private fun entry(server: Server, bytes: Long = 3L): Pair<HttpsEndpoint,DavEntry> {
        val ep = server.endpoint()
        val body = String(xml,StandardCharsets.UTF_8).replace("<d:getcontentlength>3</d:getcontentlength>",
            "<d:getcontentlength>$bytes</d:getcontentlength>").toByteArray()
        return ep to WebDavListing.parse(ep,listOf("root"),body).entries.single()
    }
    private fun failStage(server: Server, ep: HttpsEndpoint, row: DavEntry) {
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val id = UUID.randomUUID()
        try {
            DavFileImporter(transport(),stager).stage(ep,listOf("root"),
                DavListing(listOf(row),0),row,id)
            fail("Expected rejected response")
        } catch (_: IOException) {}
        assertEquals(CopyPhase.FAILED,stager.checkpoint(id)?.progress?.phase)
        assertFalse(Files.exists(root.resolve("$id.published")))
        server.requireRequest()
    }

    @Test fun authenticatedPropfindUsesPlatformTlsAndExactRequest() {
        val server = Server(valid.server,propReply(),"PROPFIND","Basic dXNlcjpwYXNz",
            DavPropfindRequest(java.net.URI("https://127.0.0.1/root/")).body())
        server.use {
            val ep = server.endpoint()
            val credential = requireNotNull(DavBasicCredential.create(ep,listOf("root"),
                "user".toCharArray(),"pass".toCharArray()))
            val listing = try { DavFolderClient(transport()).listAuthenticated(ep,listOf("root"),credential) }
                catch (e: IOException) { val message = "Authenticated PROPFIND failed: ${server.diagnostic()}; cause=${e.cause?.javaClass?.simpleName}:${e.cause?.message}"; System.err.println(message); throw AssertionError(message,e) }
            assertEquals(1,listing.entries.size)
            assertEquals("a",listing.entries.single().name)
            assertTrue(listing.complete)
            server.requireRequest()
        }
    }

    @Test fun anonymousPropfindNeverSendsAmbientCredentials() {
        val server = Server(valid.server,propReply(),"PROPFIND",null,
            DavPropfindRequest(java.net.URI("https://127.0.0.1/root/")).body())
        server.use {
            val listing = try { DavFolderClient(transport()).list(server.endpoint(),listOf("root")) }
                catch (e: IOException) { val message = "Anonymous PROPFIND failed: ${server.diagnostic()}; cause=${e.cause?.javaClass?.simpleName}:${e.cause?.message}"; System.err.println(message); throw AssertionError(message,e) }
            assertEquals("a",listing.entries.single().name)
            server.requireRequest()
        }
    }

    @Test fun authenticatedGetStreamsLargeFileIntoVerifiedPrivateStage() {
        val body = ByteArray(200_000) { (it % 251).toByte() }
        val server = Server(valid.server,reply(headers="Content-Length: ${body.size}\r\nConnection: close",body=body),
            "GET","Basic dXNlcjpwYXNz")
        server.use {
            val ep = server.endpoint()
            val row = entry(server,body.size.toLong()).second
            val root = temp.newFolder().toPath()
            val stager = PrivateCopyStager(root)
            val id = UUID.randomUUID()
            val credential = requireNotNull(DavBasicCredential.createForFile(ep,listOf("root","a"),
                "user".toCharArray(),"pass".toCharArray()))
            val receipt = try { DavFileImporter(transport(),stager).stageAuthenticated(ep,listOf("root"),
                DavListing(listOf(row),0),row,id,credential) }
                catch (e: IOException) { val message = "Authenticated GET failed: ${server.diagnostic()}; cause=${e.cause?.javaClass?.simpleName}:${e.cause?.message}"; System.err.println(message); throw AssertionError(message,e) }
            assertEquals(body.size.toLong(),receipt.evidence.bytes)
            assertEquals(CopyPhase.VERIFIED,stager.checkpoint(id)?.progress?.phase)
            assertArrayEquals(body,Files.readAllBytes(root.resolve("$id.stage")))
            server.requireRequest()
        }
    }

    @Test fun chunkedAndCloseDelimitedGetAreStreamedAndVerified() {
        for ((headers,body) in listOf(
            "Transfer-Encoding: chunked\r\nConnection: close" to "3\r\nabc\r\n0\r\n\r\n".toByteArray(),
            "Connection: close" to "abc".toByteArray())) {
            val server = Server(valid.server,reply(headers=headers,body=body),"GET")
            server.use {
                val ep = server.endpoint()
                val row = entry(server,3).second
                val root = temp.newFolder().toPath()
                val stager = PrivateCopyStager(root)
                val id = UUID.randomUUID()
                val receipt = try { DavFileImporter(transport(),stager).stage(ep,listOf("root"),
                    DavListing(listOf(row),0),row,id) }
                    catch (e: IOException) { val message = "GET failed: ${server.diagnostic()}; cause=${e.cause?.javaClass?.simpleName}:${e.cause?.message}"; System.err.println(message); throw AssertionError(message,e) }
                assertEquals(3L,receipt.evidence.bytes)
                assertEquals(CopyPhase.VERIFIED,stager.checkpoint(id)?.progress?.phase)
                server.requireRequest()
            }
        }
    }

    @Test fun zeroLengthFileIsValidAndDoesNotInventProgress() {
        val server = Server(valid.server,reply(headers="Content-Length: 0\r\nConnection: close",body=ByteArray(0)),"GET")
        server.use {
            val ep = server.endpoint()
            val row = entry(server,0).second
            val stager = PrivateCopyStager(temp.newFolder().toPath())
            val id = UUID.randomUUID()
            val receipt = try { DavFileImporter(transport(),stager).stage(ep,listOf("root"),
                DavListing(listOf(row),0),row,id) }
                catch (e: IOException) { val message = "Zero-length GET failed: ${server.diagnostic()}; cause=${e.cause?.javaClass?.simpleName}:${e.cause?.message}"; System.err.println(message); throw AssertionError(message,e) }
            assertEquals(0L,receipt.evidence.bytes)
            assertEquals(CopyPhase.VERIFIED,stager.checkpoint(id)?.progress?.phase)
            server.requireRequest()
        }
    }

    @Test fun redirectIsRejectedAndNeverFollowedWithCredentials() {
        val server = Server(valid.server,reply("302 Found","Location: https://other.invalid/root/a\r\nContent-Length: 0\r\nConnection: close",ByteArray(0)),
            "GET","Basic dXNlcjpwYXNz")
        server.use {
            val ep = server.endpoint()
            val row = entry(server,3).second
            val credential = requireNotNull(DavBasicCredential.createForFile(ep,listOf("root","a"),
                "user".toCharArray(),"pass".toCharArray()))
            val stager = PrivateCopyStager(temp.newFolder().toPath())
            val id = UUID.randomUUID()
            try {
                DavFileImporter(transport(),stager).stageAuthenticated(ep,listOf("root"),
                    DavListing(listOf(row),0),row,id,credential)
                fail("Redirect accepted")
            } catch (_: IOException) {}
            assertEquals(CopyPhase.FAILED,stager.checkpoint(id)?.progress?.phase)
            server.requireRequest()
        }
    }

    @Test fun untrustedCertificateRejectsBeforeAuthorizationIsSent() {
        val server = Server(valid.server,propReply(),"PROPFIND","Basic dTpw",
            DavPropfindRequest(java.net.URI("https://127.0.0.1/root/")).body())
        server.use {
            val ep = server.endpoint()
            val credential = requireNotNull(DavBasicCredential.create(ep,listOf("root"),"u".toCharArray(),"p".toCharArray()))
            try {
                DavFolderClient(PlatformDavTransport()).listAuthenticated(ep,listOf("root"),credential)
                fail("Untrusted TLS accepted")
            } catch (_: IOException) {}
            server.noRequest()
        }
    }

    @Test fun trustedButWrongHostnameRejectsBeforeAuthorizationIsSent() {
        val server = Server(wrongHost.server,propReply(),"PROPFIND","Basic dTpw",
            DavPropfindRequest(java.net.URI("https://127.0.0.1/root/")).body())
        server.use {
            val ep = server.endpoint()
            val credential = requireNotNull(DavBasicCredential.create(ep,listOf("root"),"u".toCharArray(),"p".toCharArray()))
            try {
                DavFolderClient(PlatformDavTransport(wrongHost.client.socketFactory as SSLSocketFactory))
                    .listAuthenticated(ep,listOf("root"),credential)
                fail("Wrong hostname accepted")
            } catch (_: IOException) {}
            server.noRequest()
        }
    }

    @Test fun duplicateOrConflictingFramingHeadersFailClosed() {
        for (headers in listOf(
            "Content-Length: 3\r\ncontent-length: 3\r\nConnection: close",
            "Content-Length: 3\r\nTransfer-Encoding: chunked\r\nConnection: close",
            "Content-Encoding: gzip\r\nContent-Length: 3\r\nConnection: close",
            "Content-Range: bytes 0-2/3\r\nContent-Length: 3\r\nConnection: close")) {
            val server = Server(valid.server,reply(headers=headers,body="abc".toByteArray()),"GET")
            server.use { failStage(server,server.endpoint(),entry(server).second) }
        }
    }

    @Test fun truncatedBodyAndMalformedChunkNeverReachVerified() {
        val responses = listOf(
            reply(headers="Content-Length: 3\r\nConnection: close",body="ab".toByteArray()),
            reply(headers="Transfer-Encoding: chunked\r\nConnection: close",body="3\r\nabcX\r\n0\r\n\r\n".toByteArray()))
        for (response in responses) {
            val server = Server(valid.server,response,"GET")
            server.use { failStage(server,server.endpoint(),entry(server).second) }
        }
    }

    @Test fun mismatchedAndOversizedDeclaredLengthsAreRejectedBeforeBody() {
        for (size in listOf(4L,DavFileImporter.MAX_BYTES+1)) {
            val server = Server(valid.server,reply(headers="Content-Length: $size\r\nConnection: close",body=ByteArray(0)),"GET")
            server.use {
                val ep = server.endpoint()
                val row = entry(server,3).second
                val root = temp.newFolder().toPath()
                val stager = PrivateCopyStager(root)
                val id = UUID.randomUUID()
                try {
                    DavFileImporter(transport(),stager).stage(ep,listOf("root"),
                        DavListing(listOf(row),0),row,id)
                    fail("Invalid length accepted")
                } catch (_: IOException) {}
                assertEquals(CopyPhase.FAILED,stager.checkpoint(id)?.progress?.phase)
                server.requireRequest()
            }
        }
    }

    @Test fun malformedDirectRequestUrisRejectedBeforeIo() {
        val transport = PlatformDavTransport()
        var checks = 0
        val cancelled = { checks++; true }
        val invalidFiles = listOf("https://127.0.0.1/root/", "https://127.0.0.1/",
            "https://127.0.0.1/root/../a", "https://127.0.0.1/root/%2Fa",
            "https://127.0.0.1/root/%252e", "https://127.0.0.1/root/%61",
            "https://127.0.0.1:443/root/a", "https://127.0.0.1:0/root/a",
            "https://127.0.0.1/root//a", "https://127.0.0.1/root/a?x=1",
            "https://127.0.0.1/root/a#x", "https://user@127.0.0.1/root/a",
            "https://EXAMPLE.invalid/root/a", "http://127.0.0.1/root/a")
        for (url in invalidFiles) {
            try {
                transport.open(DavFileRequest(java.net.URI(url),3,null,"\"v1\""),cancelled).close()
                fail("Malformed file request accepted")
            } catch (_: IOException) {}
        }
        for (url in listOf("https://127.0.0.1/root", "https://127.0.0.1/root//",
            "https://127.0.0.1/root/%2e%2e/")) {
            try {
                transport.execute(DavPropfindRequest(java.net.URI(url)),cancelled)
                fail("Malformed collection request accepted")
            } catch (_: IOException) {}
        }
        assertEquals(0,checks)
    }

    @Test fun canonicalUnicodeAndRootRequestsReachCancellationBoundary() {
        val endpoint = requireNotNull(HttpsEndpoint.parse("https://127.0.0.1"))
        val transport = PlatformDavTransport()
        var checks = 0
        val cancelled = { checks++; true }
        try {
            transport.open(DavFileRequest(requireNotNull(endpoint.resource(listOf("root","Türkçe dosya"),false)),3,null,"\"v1\""),cancelled)
            fail("Cancelled")
        } catch (_: IOException) {}
        try {
            transport.execute(DavPropfindRequest(requireNotNull(endpoint.resource(emptyList(),true))),cancelled)
            fail("Cancelled")
        } catch (_: IOException) {}
        assertEquals(2,checks)
    }

    @Test fun allBodyFramingsHaveStableEofAndSingleOpen() {
        for ((headers,body) in listOf(
            "Content-Length: 3" to "abc",
            "Transfer-Encoding: chunked" to "1\r\na\r\n2\r\nbc\r\n0\r\n\r\n",
            "Connection: close" to "abc")) {
            Server(valid.server,reply(headers=headers,body=body.toByteArray()),"GET").use { server ->
                val ep = server.endpoint()
                val uri = requireNotNull(ep.resource(listOf("root","a"),false))
                transport().open(DavFileRequest(uri,3,null,"\"v1\"")) { false }.use { response ->
                    response.openBody().use { stream ->
                        assertArrayEquals("abc".toByteArray(),stream.readNBytes(3))
                        assertEquals(-1,stream.read())
                        assertEquals(-1,stream.read(ByteArray(8)))
                        assertEquals(0,stream.read(ByteArray(0)))
                        try { response.openBody(); fail("Body opened twice") } catch (_: IOException) {}
                    }
                }
                server.requireRequest()
            }
        }
    }

    @Test fun unknownLengthOverflowAndChunkTrailersFailClosed() {
        for ((headers,body) in listOf(
            "Connection: close" to "abcd",
            "Transfer-Encoding: chunked" to "4\r\nabcd\r\n0\r\n\r\n",
            "Transfer-Encoding: chunked" to "3\r\nabc\r\n0\r\nX-Trailer: yes\r\n\r\n",
            "Transfer-Encoding: chunked" to "3;ext=yes\r\nabc\r\n0\r\n\r\n")) {
            Server(valid.server,reply(headers=headers,body=body.toByteArray()),"GET").use { server ->
                failStage(server,server.endpoint(),entry(server).second)
            }
        }
    }

    @Test fun excessiveAndMalformedResponseHeadersFailClosed() {
        val many = (1..129).joinToString("\r\n") { "X-Field-$it: a" }
        val large = (1..5).joinToString("\r\n") { "X-Field-$it: " + "a".repeat(7000) }
        for (headers in listOf(many,large,"X-Field: "+"a".repeat(8192),
            "X-Field : value"," X-Field: value","Content-Length: +3")) {
            Server(valid.server,reply(headers=headers,body=ByteArray(0)),"GET").use { server ->
                failStage(server,server.endpoint(),entry(server).second)
            }
        }
    }

    @Test fun cancellationAfterResponseBeforeBodyOpenRejectsAccess() {
        Server(valid.server,reply(headers="Content-Length: 3",body="abc".toByteArray()),"GET").use { server ->
            val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
            val uri = requireNotNull(server.endpoint().resource(listOf("root","a"),false))
            transport().open(DavFileRequest(uri,3,null,"\"v1\""),cancelled::get).use { response ->
                cancelled.set(true)
                try {
                    response.openBody().close()
                    fail("Cancelled body opened")
                } catch (_: java.io.InterruptedIOException) {}
            }
            server.requireRequest()
        }
    }

    @Test fun elapsedDeadlineAfterBodyOpenPreventsReadingBufferedBytes() {
        Server(valid.server,reply(headers="Content-Length: 3",body="abc".toByteArray()),"GET").use { server ->
            val time = java.util.concurrent.atomic.AtomicLong(0L)
            val transport = PlatformDavTransport(valid.client.socketFactory,time::get)
            val uri = requireNotNull(server.endpoint().resource(listOf("root","a"),false))
            transport.open(DavFileRequest(uri,3,null,"\"v1\"")) { false }.use { response ->
                response.openBody().use { stream ->
                    time.set(15_000_000_000L)
                    val buffer = ByteArray(3) { 42 }
                    try {
                        stream.read(buffer)
                        fail("Expired deadline accepted")
                    } catch (_: java.io.InterruptedIOException) {}
                    assertArrayEquals(ByteArray(3) { 42 },buffer)
                }
            }
            server.requireRequest()
        }
    }

    @Test fun cancelledBodyReadNeverReturnsAlreadyBufferedData() {
        Server(valid.server,reply(headers="Content-Length: 3",body="abc".toByteArray()),"GET").use { server ->
            val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
            val uri = requireNotNull(server.endpoint().resource(listOf("root","a"),false))
            transport().open(DavFileRequest(uri,3,null,"\"v1\""),cancelled::get).use { response ->
                response.openBody().use { stream ->
                    assertEquals('a'.code,stream.read())
                    cancelled.set(true)
                    try {
                        stream.read()
                        fail("Cancelled body read returned data")
                    } catch (_: java.io.InterruptedIOException) {}
                }
            }
            server.requireRequest()
        }
    }

    @Test fun cancellationBeforeSocketCreationDoesNotConnect() {
        val server = Server(valid.server,propReply(),"PROPFIND",null,
            DavPropfindRequest(java.net.URI("https://127.0.0.1/root/")).body())
        server.use {
            val ep = server.endpoint()
            try {
                DavFolderClient(transport()).list(ep,listOf("root")) { true }
                fail("Cancelled request accepted")
            } catch (_: IOException) {}
            assertEquals(0,server.requests.get())
        }
    }
    @Test fun conditionalGetRejectsChangedMissingWeakAndPreconditionFailedVersion() {
        val body = "abc".toByteArray()
        for (response in listOf(
            reply(headers="Content-Length: 3",body=body,tag="\"v2\""),
            reply(headers="Content-Length: 3",body=body,tag=null),
            reply(headers="Content-Length: 3",body=body,tag="W/\"v1\""),
            reply("412 Precondition Failed","Content-Length: 0",ByteArray(0)))) {
            Server(valid.server,response,"GET").use { server ->
                val (ep,row) = entry(server)
                failStage(server,ep,row)
            }
        }
    }

}
