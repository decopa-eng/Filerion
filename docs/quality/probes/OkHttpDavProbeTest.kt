package com.decopa.filerion.core

import java.io.IOException
import java.net.InetAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.security.MessageDigest
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.X509TrustManager
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Host JVM only: ephemeral certificate and loopback socket. No global TLS mutation,
 * external host, production credential or embedded private key.
 */
class OkHttpDavProbeTest {
    @get:Rule val temp = TemporaryFolder()
    private data class Material(val server: SSLContext, val client: SSLContext, val trust: X509TrustManager)

    private fun material(wrongHost: Boolean = false): Material {
        val folder = temp.newFolder().toPath()
        val store = folder.resolve("fixture.p12")
        val log = folder.resolve("keytool.log")
        val exe = if (System.getProperty("os.name")?.startsWith("Windows", true) == true) "keytool.exe" else "keytool"
        val keytool = Path.of(System.getProperty("java.home"),"bin",exe).toString()
        val password = "fixture-only"
        val san = if (wrongHost) "dns:wrong.invalid" else "ip:127.0.0.1"
        val process = ProcessBuilder(keytool,"-genkeypair","-alias","fixture",
            "-keyalg","RSA","-keysize","2048","-validity","2","-dname","CN=fixture.invalid",
            "-ext","SAN=$san","-storetype","PKCS12","-keystore",store.toString(),
            "-storepass",password,"-keypass",password,"-noprompt")
            .redirectErrorStream(true).redirectOutput(log.toFile()).start()
        try {
            check(process.waitFor(30,TimeUnit.SECONDS)) { "Fixture keytool timeout" }
            check(process.exitValue() == 0) { "Fixture keytool failed" }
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
        val server = SSLContext.getInstance("TLS").apply { init(km.keyManagers,null,null) }
        val client = SSLContext.getInstance("TLS").apply { init(null,tm.trustManagers,null) }
        return Material(server,client,tm.trustManagers.filterIsInstance<X509TrustManager>().single())
    }

    private class Server(context: SSLContext, private val response: String,
                         private val expectedAuthorization: String? = null,
                         private val fileRequest: Boolean = false) : AutoCloseable {
        private val socket = context.serverSocketFactory.createServerSocket(
            0,1,InetAddress.getByAddress(byteArrayOf(127,0,0,1))) as SSLServerSocket
        private val accepted = AtomicReference<SSLSocket?>()
        private val failure = AtomicReference<Throwable?>()
        val requests = AtomicInteger()
        val headerBytes = AtomicInteger()
        val port: Int = socket.localPort
        private val thread = Thread({
            try {
                socket.soTimeout = 10000
                (socket.accept() as SSLSocket).use { peer ->
                    accepted.set(peer)
                    peer.soTimeout = 5000
                    peer.startHandshake()
                    val input = peer.inputStream
                    val header = StringBuilder()
                    while (header.length < 8192 && !header.endsWith("\r\n\r\n")) {
                        val byte = input.read()
                        if (byte < 0) throw IOException("Fixture request ended")
                        headerBytes.incrementAndGet()
                        header.append(byte.toChar())
                    }
                    check(header.endsWith("\r\n\r\n"))
                    check(header.startsWith(if (fileRequest) "GET /root/a HTTP/1." else "PROPFIND /root/ HTTP/1."))
                    val fields = header.toString().split("\r\n").drop(1).filter { it.contains(':') }
                        .associate { it.substringBefore(':').lowercase(java.util.Locale.ROOT) to it.substringAfter(':').trim() }
                    check(fields["accept-encoding"] == "identity")
                    check(fields["authorization"] == expectedAuthorization && "cookie" !in fields)
                    check("range" !in fields && "transfer-encoding" !in fields)
                    if (fileRequest) {
                        check("depth" !in fields && (fields["content-length"] == null || fields["content-length"] == "0"))
                    } else {
                        check(fields["depth"] == "1")
                        val length = requireNotNull(fields["content-length"]).toInt()
                        val expected = DavPropfindRequest(java.net.URI("https://127.0.0.1/root/")).body()
                        check(length == expected.size)
                        check(input.readNBytes(length).contentEquals(expected))
                    }
                    requests.incrementAndGet()
                    peer.outputStream.write(response.toByteArray(Charsets.US_ASCII))
                    peer.outputStream.flush()
                }
            } catch (t: Throwable) {
                failure.set(t)
            } finally {
                accepted.set(null)
            }
        },"filerion-test-tls").apply { isDaemon = true; start() }

        fun endpoint() = requireNotNull(HttpsEndpoint.parse("https://127.0.0.1:$port"))
        fun requireRequest() {
            thread.join(5000)
            check(!thread.isAlive) { "Fixture server did not complete" }
            failure.get()?.let { throw AssertionError("Fixture server failed",it) }
            assertEquals(1,requests.get())
        }
        override fun close() {
            socket.close()
            accepted.get()?.close()
            thread.join(6000)
            check(!thread.isAlive) { "Fixture server leaked" }
        }
    }

    private fun client(m: Material) = DavFolderClient(OkHttpDavProbe(m.client to m.trust))
    private fun reject(action: () -> Unit) {
        try { action() } catch (e: IOException) { assertNull(e.cause); return }
        fail("Expected IOException")
    }
    private val xml = """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/root/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response><d:response><d:href>/root/a</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>3</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>"""
    private fun response(body: String = xml, extra: String = "", length: Int = body.length) =
        "HTTP/1.1 207 Multi-Status\r\nContent-Type: application/xml\r\nContent-Length: $length\r\n$extra"+"Connection: close\r\n\r\n$body"

    @Test fun actualPropfindAndMultiStatus() {
        val m = material()
        Server(m.server,response()).use { server ->
            val listing = client(m).list(server.endpoint(),listOf("root"))
            assertTrue(listing.complete)
            assertEquals("a",listing.entries.single().name)
            assertEquals(3L,listing.entries.single().bytes)
            server.requireRequest()
        }
    }
    @Test fun untrustedDefaultCertificateRejected() {
        val m = material()
        Server(m.server,response()).use { server ->
            reject { DavFolderClient(OkHttpDavProbe()).list(server.endpoint(),listOf("root")) }
            assertEquals(0,server.requests.get())
            assertEquals(0,server.headerBytes.get())
        }
    }
    @Test fun wrongSanRejectedEvenWithFixtureTrust() {
        val m = material(true)
        Server(m.server,response()).use { server ->
            reject { client(m).list(server.endpoint(),listOf("root")) }
            assertEquals(0,server.requests.get())
            assertEquals(0,server.headerBytes.get())
        }
    }
    @Test fun redirectNeverAccepted() {
        val m = material()
        Server(m.server,"HTTP/1.1 302 Found\r\nLocation: /other/\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").use { server ->
            reject { client(m).list(server.endpoint(),listOf("root")) }
            server.requireRequest()
        }
    }
    @Test fun oversizedAndTruncatedBodyRejected() {
        val m = material()
        for (reply in listOf(response("",length=1024*1024+1),response(xml,length=xml.length+1))) {
            Server(m.server,reply).use { server ->
                reject { client(m).list(server.endpoint(),listOf("root")) }
                server.requireRequest()
            }
        }
    }
    @Test fun compressedAndConflictingMetadataRejected() {
        val m = material()
        for (reply in listOf(response(extra="Content-Encoding: gzip\r\n"),
            response(extra="Content-Length: 3\r\n"),response(extra="Content-Range: bytes 0-2/10\r\n"))) {
            Server(m.server,reply).use { server ->
                reject { client(m).list(server.endpoint(),listOf("root")) }
                server.requireRequest()
            }
        }
    }
    @Test fun explicitBasicOverVerifiedFixtureTls() {
        val m = material()
        Server(m.server,response(),"Basic dXNlcjpwYXNz").use { server ->
            val ep = server.endpoint()
            val c = requireNotNull(DavBasicCredential.create(ep,listOf("root"),"user".toCharArray(),"pass".toCharArray()))
            assertTrue(client(m).listAuthenticated(ep,listOf("root"),c).complete)
            server.requireRequest()
            reject { client(m).listAuthenticated(ep,listOf("root"),c) }
        }
    }
    @Test fun basicChallengeAndRedirectAreNotRetried() {
        val m = material()
        for (reply in listOf("HTTP/1.1 401 Unauthorized\r\nWWW-Authenticate: Basic realm=\"fixture\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
            "HTTP/1.1 302 Found\r\nLocation: /other/\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")) {
            Server(m.server,reply,"Basic dXNlcjpwYXNz").use { server ->
                val ep = server.endpoint()
                val c = requireNotNull(DavBasicCredential.create(ep,listOf("root"),"user".toCharArray(),"pass".toCharArray()))
                reject { client(m).listAuthenticated(ep,listOf("root"),c) }
                server.requireRequest()
            }
        }
    }
    @Test fun credentialsAreNotSentWhenCertificateUntrusted() {
        val m = material()
        Server(m.server,response(),"Basic dXNlcjpwYXNz").use { server ->
            val ep = server.endpoint()
            val c = requireNotNull(DavBasicCredential.create(ep,listOf("root"),"user".toCharArray(),"pass".toCharArray()))
            reject { DavFolderClient(OkHttpDavProbe()).listAuthenticated(ep,listOf("root"),c) }
            assertEquals(0,server.requests.get())
            assertEquals(0,server.headerBytes.get())
        }
    }
    @Test fun cancelledAndNonLoopbackAreRejectedBeforeIo() {
        val endpoint = requireNotNull(HttpsEndpoint.parse("https://nas.example"))
        reject { DavFolderClient(OkHttpDavProbe()).list(endpoint,listOf("root")) }
        reject { DavFolderClient(OkHttpDavProbe()).list(endpoint,listOf("root")) { true } }
    }

    private fun listing(ep: HttpsEndpoint, size: Int): DavListing =
        WebDavListing.parse(ep,listOf("root"),xml.replace("<d:getcontentlength>3</d:getcontentlength>",
            "<d:getcontentlength>$size</d:getcontentlength>").toByteArray())

    private fun fileReply(body: String = "abc", length: Int? = body.length, extra: String = "",
                          status: String = "200 OK") =
        "HTTP/1.1 $status\r\n" + (if (length == null) "" else "Content-Length: $length\r\n") +
        extra + "Connection: close\r\n\r\n" + body

    @Test fun realAuthenticatedGetStagesAndVerifiesMultiBufferFile() {
        val m = material()
        val body = "abcdef0123456789".repeat(10000)
        Server(m.server,fileReply(body),"Basic dXNlcjpwYXNz",fileRequest=true).use { server ->
            val ep = server.endpoint()
            val snapshot = listing(ep,body.length)
            val root = temp.newFolder().toPath()
            val stager = PrivateCopyStager(root)
            val id = UUID.randomUUID()
            val credential = requireNotNull(DavBasicCredential.createForFile(ep,listOf("root","a"),
                "user".toCharArray(),"pass".toCharArray()))
            val result = DavFileImporter(OkHttpDavProbe(m.client to m.trust),stager)
                .stageAuthenticated(ep,listOf("root"),snapshot,snapshot.entries.single(),id,credential)
            assertEquals(body.length.toLong(),result.evidence.bytes)
            assertArrayEquals(body.toByteArray(),Files.readAllBytes(root.resolve("$id.stage")))
            val digest = MessageDigest.getInstance("SHA-256").digest(body.toByteArray())
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            assertEquals(digest,result.evidence.sha256)
            assertEquals(CopyPhase.VERIFIED,stager.checkpoint(id)?.progress?.phase)
            assertFalse(Files.exists(root.resolve("$id.published")))
            server.requireRequest()
        }
    }

    @Test fun realGetWithoutDeclaredLengthUsesObservedBound() {
        val m = material()
        Server(m.server,fileReply(length=null),fileRequest=true).use { server ->
            val ep = server.endpoint()
            val snapshot = listing(ep,3)
            val stager = PrivateCopyStager(temp.newFolder().toPath())
            val id = UUID.randomUUID()
            val result = DavFileImporter(OkHttpDavProbe(m.client to m.trust),stager)
                .stage(ep,listOf("root"),snapshot,snapshot.entries.single(),id)
            assertEquals(3L,result.evidence.bytes)
            assertEquals(CopyPhase.VERIFIED,stager.checkpoint(id)?.progress?.phase)
            server.requireRequest()
        }
    }

    @Test fun realGetRejectsRedirectRangeAndInvalidFraming() {
        val m = material()
        for (reply in listOf(fileReply(status="302 Found",extra="Location: /other\r\n"),
            fileReply(status="206 Partial Content",extra="Content-Range: bytes 0-2/8\r\n"),
            fileReply(extra="Content-Encoding: gzip\r\n"),fileReply(extra="Content-Length: 3\r\n"),
            fileReply(extra="Transfer-Encoding: chunked\r\n"),fileReply(length=4))) {
            Server(m.server,reply,fileRequest=true).use { server ->
                val ep = server.endpoint()
                val snapshot = listing(ep,3)
                val root = temp.newFolder().toPath()
                val stager = PrivateCopyStager(root)
                val id = UUID.randomUUID()
                reject { DavFileImporter(OkHttpDavProbe(m.client to m.trust),stager)
                    .stage(ep,listOf("root"),snapshot,snapshot.entries.single(),id) }
                assertEquals(CopyPhase.FAILED,stager.checkpoint(id)?.progress?.phase)
                assertFalse(Files.exists(root.resolve("$id.stage")))
                server.requireRequest()
            }
        }
    }

    @Test fun realGetTruncatedAndOverlongBodiesNeverVerify() {
        val m = material()
        for (reply in listOf(fileReply("ab",length=3),fileReply("abcd",length=null))) {
            Server(m.server,reply,fileRequest=true).use { server ->
                val ep = server.endpoint()
                val snapshot = listing(ep,3)
                val root = temp.newFolder().toPath()
                val stager = PrivateCopyStager(root)
                val id = UUID.randomUUID()
                reject { DavFileImporter(OkHttpDavProbe(m.client to m.trust),stager)
                    .stage(ep,listOf("root"),snapshot,snapshot.entries.single(),id) }
                assertEquals(CopyPhase.FAILED,stager.checkpoint(id)?.progress?.phase)
                assertTrue(Files.size(root.resolve("$id.stage")) <= 3)
                assertFalse(Files.exists(root.resolve("$id.published")))
                server.requireRequest()
            }
        }
    }

    @Test fun realGetUntrustedCertificateDoesNotSendCredential() {
        val m = material()
        Server(m.server,fileReply(),"Basic dXNlcjpwYXNz",fileRequest=true).use { server ->
            val ep = server.endpoint()
            val snapshot = listing(ep,3)
            val stager = PrivateCopyStager(temp.newFolder().toPath())
            val id = UUID.randomUUID()
            val credential = requireNotNull(DavBasicCredential.createForFile(ep,listOf("root","a"),
                "user".toCharArray(),"pass".toCharArray()))
            reject { DavFileImporter(OkHttpDavProbe(),stager)
                .stageAuthenticated(ep,listOf("root"),snapshot,snapshot.entries.single(),id,credential) }
            assertEquals(CopyPhase.FAILED,stager.checkpoint(id)?.progress?.phase)
            assertEquals(0,server.requests.get())
            assertEquals(0,server.headerBytes.get())
        }
    }

    @Test fun realGetZeroLengthAndCooperativeCancellation() {
        val m = material()
        Server(m.server,fileReply(""),fileRequest=true).use { server ->
            val ep = server.endpoint()
            val snapshot = listing(ep,0)
            val stager = PrivateCopyStager(temp.newFolder().toPath())
            val id = UUID.randomUUID()
            val result = DavFileImporter(OkHttpDavProbe(m.client to m.trust),stager)
                .stage(ep,listOf("root"),snapshot,snapshot.entries.single(),id)
            assertEquals(0L,result.evidence.bytes)
            server.requireRequest()
        }
        val ep = requireNotNull(HttpsEndpoint.parse("https://nas.example"))
        val snapshot = listing(ep,3)
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val id = UUID.randomUUID()
        reject { DavFileImporter(OkHttpDavProbe(),stager)
            .stage(ep,listOf("root"),snapshot,snapshot.entries.single(),id,cancelled={true}) }
        assertNull(stager.checkpoint(id))
    }
}
