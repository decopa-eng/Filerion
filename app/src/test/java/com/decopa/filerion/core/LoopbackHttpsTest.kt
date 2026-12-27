package com.decopa.filerion.core

import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection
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
class LoopbackHttpsTest {
    @get:Rule val temp = TemporaryFolder()
    private data class Material(val server: SSLContext, val client: SSLContext)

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
        return Material(server,client)
    }

    private class Server(context: SSLContext, private val response: String) : AutoCloseable {
        private val socket = context.serverSocketFactory.createServerSocket(
            0,1,InetAddress.getByAddress(byteArrayOf(127,0,0,1))) as SSLServerSocket
        private val accepted = AtomicReference<SSLSocket?>()
        private val failure = AtomicReference<Throwable?>()
        val requests = AtomicInteger()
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
                        header.append(byte.toChar())
                    }
                    check(header.endsWith("\r\n\r\n"))
                    check(header.startsWith("GET /file HTTP/1."))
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

    private fun trusted(material: Material) = BoundedHttpsReader({ uri ->
        // Test-only per-connection trust of the ephemeral cert. Default hostname verifier stays intact.
        (uri.toURL().openConnection(Proxy.NO_PROXY) as HttpsURLConnection).apply {
            sslSocketFactory = material.client.socketFactory
        }
    })

    private fun reject(reason: HttpsReadFailure, action: () -> Unit) {
        try { action() } catch (e: HttpsReadException) {
            assertEquals(reason,e.reason)
            assertEquals(reason.name,e.message)
            assertNull(e.cause)
            return
        }
        fail("Expected $reason")
    }

    private val ok = "HTTP/1.1 200 OK\r\nContent-Length: 3\r\nContent-Type: text/plain\r\nConnection: close\r\n\r\nabc"

    @Test fun trustedLoopbackWithMatchingIpSanReadsExactBody() {
        val m = material()
        Server(m.server,ok).use { server ->
            val result = trusted(m).get(server.endpoint(),listOf("file"))
            assertArrayEquals("abc".toByteArray(),result.body)
            assertEquals("text/plain",result.contentType)
            server.requireRequest()
        }
    }

    @Test fun defaultTrustRejectsEphemeralUntrustedCertificate() {
        val m = material()
        Server(m.server,ok).use { server ->
            reject(HttpsReadFailure.TRANSPORT) {
                BoundedHttpsReader().get(server.endpoint(),listOf("file"))
            }
            assertEquals(0,server.requests.get())
        }
    }

    @Test fun trustedCertificateWithWrongSanStillRejected() {
        val m = material(wrongHost=true)
        Server(m.server,ok).use { server ->
            reject(HttpsReadFailure.TRANSPORT) {
                trusted(m).get(server.endpoint(),listOf("file"))
            }
            assertEquals(0,server.requests.get())
        }
    }

    @Test fun realRedirectResponseIsRejectedWithoutSecondRequest() {
        val m = material()
        val redirect = "HTTP/1.1 302 Found\r\nLocation: /other\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        Server(m.server,redirect).use { server ->
            reject(HttpsReadFailure.REDIRECT) {
                trusted(m).get(server.endpoint(),listOf("file"))
            }
            server.requireRequest()
        }
    }
}
