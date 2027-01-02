package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Local synthetic certificates and loopback only; no global trust configuration. */
class PeerTlsTransportTest {
    @get:Rule val temp = TemporaryFolder()
    private val session = UUID.randomUUID()
    private val loopback = InetAddress.getByAddress(byteArrayOf(127,0,0,1))
    private val password = "fixture-only".toCharArray()

    private data class Material(val client: SSLContext, val server: SSLContext,
                                val noClientKey: SSLContext, val clientPin: ByteArray,
                                val serverPin: ByteArray, val clientKeys: KeyStore,
                                val serverKeys: KeyStore)
    private val material by lazy { material() }

    private fun keys(name: String, vararg extensions: String, ec: Boolean = false): KeyStore {
        val store = temp.root.toPath().resolve("$name.p12")
        val log = temp.root.toPath().resolve("$name.log")
        val exe = if (System.getProperty("os.name").startsWith("Windows",true)) "keytool.exe" else "keytool"
        val args = mutableListOf(Path.of(System.getProperty("java.home"),"bin",exe).toString(),
            "-genkeypair","-alias",name,"-keyalg",if (ec) "EC" else "RSA",
            "-validity","2",
            "-dname","CN=$name.invalid","-storetype","PKCS12","-keystore",store.toString(),
            "-storepass",String(password),"-keypass",String(password),"-noprompt")
        args.addAll(if (ec) listOf("-groupname","secp256r1") else listOf("-keysize","2048"))
        for (extension in extensions) args.addAll(listOf("-ext",extension))
        val process = ProcessBuilder(args).redirectErrorStream(true).redirectOutput(log.toFile()).start()
        try {
            check(process.waitFor(30,TimeUnit.SECONDS) && process.exitValue()==0) { "Fixture keytool failed" }
        } finally {
            if (process.isAlive) { process.destroyForcibly(); process.waitFor(5,TimeUnit.SECONDS) }
        }
        return KeyStore.getInstance("PKCS12").apply {
            Files.newInputStream(store).use { load(it,password) }
        }
    }

    private fun material(): Material {
        val client = keys("client")
        val server = keys("server")
        val clientCert = client.getCertificate("client")
        val serverCert = server.getCertificate("server")
        val trust = KeyStore.getInstance("PKCS12").apply {
            load(null,null)
            setCertificateEntry("client",clientCert)
            setCertificateEntry("server",serverCert)
        }
        val tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tm.init(trust)
        fun context(keys: KeyStore?): SSLContext {
            val km = keys?.let { keyStore ->
                KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                    init(keyStore,password)
                }.keyManagers
            }
            return SSLContext.getInstance("TLS").apply { init(km,tm.trustManagers,null) }
        }
        fun pin(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        return Material(context(client),context(server),context(null),pin(clientCert.encoded),pin(serverCert.encoded),client,server)
    }

    private fun workspace() = PrivateCopyStager(temp.newFolder().toPath())
    private fun executor() = Executors.newFixedThreadPool(2) { task ->
        Thread(task,"peer-tls-fixture").apply { isDaemon = true }
    }
    private fun listener() = (material.server.serverSocketFactory.createServerSocket(0,1,loopback) as SSLServerSocket)
        .apply { soTimeout=5_000 }
    private fun rejected(future: java.util.concurrent.Future<*>) {
        try { future.get(15,TimeUnit.SECONDS); fail("Expected TLS rejection") }
        catch (e: ExecutionException) { assertTrue(e.cause is IOException) }
    }

    @Test fun enrollmentRequiresExactDerAndIndependentlyVerifiedFullFingerprint() {
        val m = material
        val cert = m.serverKeys.getCertificate("server") as java.security.cert.X509Certificate
        val der = cert.encoded
        val hex = m.serverPin.joinToString("") { "%02x".format(it.toInt() and 255) }
        assertEquals(hex,PeerCertificateEnrollment.candidateFingerprint(der))
        val approved = requireNotNull(PeerCertificateEnrollment.approve(der,hex))
        assertArrayEquals(cert.encoded,approved.encoded)
        val wrong = (if (hex[0]=='0') "1" else "0")+hex.drop(1)
        assertNull(PeerCertificateEnrollment.approve(der,wrong))
        assertNull(PeerCertificateEnrollment.approve(der,hex.take(16)))
        assertNull(PeerCertificateEnrollment.approve(der,"A"+hex.drop(1)))
        val mutable = der.copyOf()
        val retained = requireNotNull(PeerCertificateEnrollment.approve(mutable,hex))
        mutable.fill(0)
        assertArrayEquals(der,retained.encoded)
    }

    @Test fun enrollmentRejectsTrailingCertificatesMalformedAndOversizedInput() {
        val cert = material.serverKeys.getCertificate("server")
        val der = cert.encoded
        for (invalid in listOf(ByteArray(0),byteArrayOf(1,2,3),der.copyOf(der.size-1),
                der+byteArrayOf(0),der+der,ByteArray(PeerCertificateEnrollment.MAX_DER_BYTES+1))) {
            val matching = MessageDigest.getInstance("SHA-256").digest(invalid)
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            assertNull(PeerCertificateEnrollment.candidateFingerprint(invalid))
            assertNull(PeerCertificateEnrollment.approve(invalid,matching))
        }
    }

    @Test fun caAndNonSigningCertificatesCannotEnterTlsTrustContextEvenWithMatchingPin() {
        val m = material
        val cases = listOf(
            keys("ca","bc=ca:true").getCertificate("ca"),
            keys("encipher-only","ku=keyEncipherment").getCertificate("encipher-only"))
        for (raw in cases) {
            val cert = raw as java.security.cert.X509Certificate
            val pin = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            val hex = pin.joinToString("") { "%02x".format(it.toInt() and 255) }
            assertNull(PeerCertificateEnrollment.candidateFingerprint(cert.encoded))
            assertNull(PeerCertificateEnrollment.approve(cert.encoded,hex))
            assertNull(PeerCertificateEnrollment.verify(cert.encoded,pin))
            try {
                PeerTlsContext.create(m.clientKeys,password,cert,pin)
                fail("Restricted certificate entered trust context")
            } catch (_: IOException) {}
        }
    }

    @Test fun trustRecordPersistsExactPeerAndRequiresExplicitForgetBeforeReplacement() {
        val m = material
        val root = temp.newFolder().toPath()
        val server = m.serverKeys.getCertificate("server").encoded
        val client = m.clientKeys.getCertificate("client").encoded
        val serverHex = m.serverPin.joinToString("") { "%02x".format(it.toInt() and 255) }
        val clientHex = m.clientPin.joinToString("") { "%02x".format(it.toInt() and 255) }
        val store = PeerTrustStore(root)
        assertNull(store.read())
        try { store.enroll(server,clientHex); fail("Wrong fingerprint accepted") }
        catch (_: IOException) {}
        assertNull(store.read())
        val record = store.enroll(server,serverHex)
        assertArrayEquals(m.serverPin,record.fingerprint())
        record.fingerprint().fill(0)
        assertArrayEquals(m.serverPin,record.fingerprint())
        val reopened = PeerTrustStore(root)
        val retained = requireNotNull(reopened.read())
        assertArrayEquals(server,retained.certificate.encoded)
        try { reopened.enroll(client,clientHex); fail("Silent trust replacement") }
        catch (_: IOException) {}
        assertFalse(reopened.forget(m.clientPin))
        assertArrayEquals(server,requireNotNull(reopened.read()).certificate.encoded)
        assertTrue(reopened.forget(m.serverPin))
        assertNull(reopened.read())
        assertFalse(reopened.forget(m.serverPin))
        assertArrayEquals(client,reopened.enroll(client,clientHex).certificate.encoded)
    }

    @Test fun revokedPairingAuthorityPreventsTrustPublicationAndDeletion() {
        val m = material
        val der = m.serverKeys.getCertificate("server").encoded
        val hex = requireNotNull(PeerCertificateEnrollment.candidateFingerprint(der))
        val root = temp.newFolder().toPath()
        val store = PeerTrustStore(root)
        fun reject(action: () -> Unit) {
            try { action(); fail("Revoked trust mutation succeeded") }
            catch (_: StagedCopy.Cancelled) { }
        }
        // Measure the successful path's observations instead of assuming
        // how many writes a FileChannel needs to complete a record.
        var observations = 0
        store.enroll(der,hex) { observations++; false }
        assertTrue(observations >= 4)
        assertTrue(store.forget(m.serverPin))
        for (stop in 1..observations) {
            var checks = 0
            reject { store.enroll(der,hex) { ++checks >= stop } }
            assertNull(store.read())
            Files.list(root).use { assertEquals(0L,it.count()) }
        }
        reject { store.enroll(der,hex) { throw SecurityException("Authority unavailable") } }
        assertNull(store.read())
        store.enroll(der,hex)
        val binding = requireNotNull(store.bind())
        reject { store.forget(m.serverPin) { true } }
        assertFalse(binding.isRevoked())
        assertArrayEquals(der,requireNotNull(store.read()).certificate.encoded)
        var checks = 0
        reject { store.forget(m.serverPin) { ++checks >= 3 } }
        assertTrue(binding.isRevoked())
        assertArrayEquals(der,requireNotNull(store.read()).certificate.encoded)
        val fresh = requireNotNull(store.bind())
        assertNotSame(binding,fresh)
        assertTrue(store.forget(m.serverPin))
        assertTrue(fresh.isRevoked())
        assertNull(store.read())
    }

    @Test fun damagedTrustRecordFailsClosedAndCannotBeSilentlyReplaced() {
        val m = material
        val der = m.serverKeys.getCertificate("server").encoded
        val hex = m.serverPin.joinToString("") { "%02x".format(it.toInt() and 255) }
        for (damage in 0..3) {
            val root = temp.newFolder().toPath()
            val store = PeerTrustStore(root)
            store.enroll(der,hex)
            val path = root.resolve("peer.trust")
            val original = Files.readAllBytes(path)
            val invalid = when (damage) {
                0 -> original.copyOf().apply { this[4]=2 }
                1 -> original.copyOf().apply { this[lastIndex]=(this[lastIndex].toInt() xor 1).toByte() }
                2 -> original.copyOf(original.size-1)
                else -> original+byteArrayOf(0)
            }
            Files.write(path,invalid)
            try { store.read(); fail("Damaged trust accepted") } catch (_: IOException) {}
            try { store.enroll(der,hex); fail("Damaged trust overwritten") } catch (_: IOException) {}
            try { store.forget(m.serverPin); fail("Damaged record deleted") } catch (_: IOException) {}
            assertArrayEquals(invalid,Files.readAllBytes(path))
        }
    }

    @Test fun trustBindingIsExclusiveSingleUseAndNeverRevivesAfterForget() {
        val m = material
        val store = PeerTrustStore(temp.newFolder().toPath())
        val der = m.serverKeys.getCertificate("server").encoded
        val hex = m.serverPin.joinToString("") { "%02x".format(it.toInt() and 255) }
        assertNull(store.bind())
        store.enroll(der,hex)
        val binding = requireNotNull(store.bind())
        assertNull(store.bind())
        assertTrue(binding.claim())
        assertFalse(binding.claim())
        assertFalse(store.forget(m.clientPin))
        assertFalse(binding.isRevoked())
        assertTrue(store.forget(m.serverPin))
        assertTrue(binding.isRevoked())
        store.enroll(der,hex)
        val next = requireNotNull(store.bind())
        assertTrue(binding.isRevoked())
        assertFalse(binding.claim())
        binding.close()
        assertNull(store.bind())
        assertTrue(next.claim())
        next.close()
        assertNotNull(store.bind()?.also { it.close() })
    }

    @Test fun forgettingEnrolledPeerInterruptsBlockedTlsReceiveAndPreventsReuse() {
        val m = material
        val store = PeerTrustStore(temp.newFolder().toPath())
        val der = m.serverKeys.getCertificate("server").encoded
        val hex = m.serverPin.joinToString("") { "%02x".format(it.toInt() and 255) }
        store.enroll(der,hex)
        val binding = requireNotNull(store.bind())
        val context = PeerTlsContext.create(m.clientKeys,password,
            binding.record.certificate,binding.record.fingerprint())
        val scope = PeerReadGrant.Scope(UUID.randomUUID(),0,
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
        val root = temp.newFolder().toPath()
        val target = PrivateCopyStager(root)
        val consent = requireNotNull(PeerReceiveConsent.approve(session,scope,m.serverPin,target))
        val ready = CountDownLatch(1)
        val pool = executor()
        try {
            listener().use { listener ->
                val observer = pool.submit {
                    (listener.accept() as SSLSocket).use { socket ->
                        socket.needClientAuth=true
                        socket.soTimeout=10_000
                        socket.startHandshake()
                        ready.countDown()
                        try { socket.inputStream.read() } catch (_: IOException) {}
                    }
                }
                val socket = context.socketFactory.createSocket(loopback,listener.localPort) as SSLSocket
                val receiver = pool.submit<PrivateStageReceipt> {
                    PeerTlsTransport.receiveEnrolled(socket,binding,consent,target)
                }
                assertTrue(ready.await(10,TimeUnit.SECONDS))
                assertTrue(store.forget(m.serverPin))
                try { receiver.get(3,TimeUnit.SECONDS); fail("Expected revoked trust exchange") }
                catch (e: ExecutionException) { assertTrue(e.cause is StagedCopy.Cancelled) }
                assertTrue(socket.isClosed)
                assertTrue(binding.isRevoked())
                assertEquals(0L,Files.list(root).use { it.count() })
                observer.get(5,TimeUnit.SECONDS)
            }
            store.enroll(der,hex)
            val staleSocket = context.socketFactory.createSocket() as SSLSocket
            val freshTarget = workspace()
            val freshConsent = requireNotNull(PeerReceiveConsent.approve(session,scope,m.serverPin,freshTarget))
            try {
                PeerTlsTransport.receiveEnrolled(staleSocket,binding,freshConsent,freshTarget)
                fail("Stale trust binding accepted")
            } catch (_: IOException) {}
            assertTrue(staleSocket.isClosed)
            assertTrue(freshConsent.transportCancelled())
        } finally { binding.close(); consent.close(); pool.shutdownNow() }
    }

    @Test fun scopedLocalIdentityRejectsMismatchedKeyAndUnrelatedAlias() {
        val m = material
        val key = m.clientKeys.getKey("client",password) as java.security.PrivateKey
        val cert = m.clientKeys.getCertificate("client") as java.security.cert.X509Certificate
        val other = m.serverKeys.getCertificate("server") as java.security.cert.X509Certificate
        try { PeerLocalIdentity.create(key,other); fail("Mismatched key accepted") }
        catch (_: IOException) {}
        val identity = PeerLocalIdentity.create(key,cert)
        val manager = identity.manager()
        assertNull(manager.getPrivateKey("unrelated"))
        assertNull(manager.getCertificateChain("unrelated"))
        assertNull(manager.chooseClientAlias(arrayOf("EC"),null,null))
        assertNull(manager.chooseServerAlias("RSA",arrayOf(other.issuerX500Principal),null))
        val alias = requireNotNull(manager.chooseClientAlias(arrayOf("RSA"),null,null))
        assertSame(key,manager.getPrivateKey(alias))
        assertArrayEquals(cert.encoded,requireNotNull(manager.getCertificateChain(alias))[0].encoded)
    }

    @Test fun exactKeyHandleAndStoredTrustBuildMutualTlsContexts() {
        val m = material
        fun identity(keys: KeyStore, alias: String) = PeerLocalIdentity.create(
            keys.getKey(alias,password) as java.security.PrivateKey,
            keys.getCertificate(alias) as java.security.cert.X509Certificate)
        fun binding(cert: java.security.cert.Certificate): PeerTrustStore.Binding {
            val store = PeerTrustStore(temp.newFolder().toPath())
            val der = cert.encoded
            store.enroll(der,requireNotNull(PeerCertificateEnrollment.candidateFingerprint(der)))
            return requireNotNull(store.bind())
        }
        val clientBinding = binding(m.serverKeys.getCertificate("server"))
        val serverBinding = binding(m.clientKeys.getCertificate("client"))
        val clientIdentity = identity(m.clientKeys,"client")
        val serverIdentity = identity(m.serverKeys,"server")
        val pool = executor()
        try {
            val client = PeerTlsContext.create(clientIdentity,clientBinding)
            val server = PeerTlsContext.create(serverIdentity,serverBinding)
            (server.serverSocketFactory.createServerSocket(0,1,loopback) as SSLServerSocket).use { listener ->
                listener.soTimeout=5_000
                val remote = pool.submit<Int> {
                    (listener.accept() as SSLSocket).use { socket ->
                        socket.needClientAuth=true
                        socket.enabledProtocols=arrayOf("TLSv1.3")
                        socket.soTimeout=5_000
                        socket.startHandshake()
                        socket.inputStream.read()
                    }
                }
                (client.socketFactory.createSocket(loopback,listener.localPort) as SSLSocket).use { socket ->
                    socket.enabledProtocols=arrayOf("TLSv1.3")
                    socket.soTimeout=5_000
                    socket.startHandshake()
                    socket.outputStream.write(42)
                    socket.outputStream.flush()
                    assertEquals(42,remote.get(10,TimeUnit.SECONDS).toInt())
                }
            }
            clientBinding.close()
            try { PeerTlsContext.create(clientIdentity,clientBinding); fail("Revoked binding accepted") }
            catch (_: IOException) {}
        } finally { clientBinding.close(); serverBinding.close(); pool.shutdownNow() }
    }

    @Test fun p256IdentityUsesExactEnrolledContextForMutualTlsTransfer() {
        val clientKeys = keys("ec-client",ec=true)
        val serverKeys = keys("ec-server",ec=true)
        fun identity(keys: KeyStore, alias: String) = PeerLocalIdentity.create(
            keys.getKey(alias,password) as java.security.PrivateKey,
            keys.getCertificate(alias) as java.security.cert.X509Certificate)
        val clientIdentity = identity(clientKeys,"ec-client")
        val serverIdentity = identity(serverKeys,"ec-server")
        fun storeFor(cert: java.security.cert.X509Certificate): PeerTrustStore {
            val der = cert.encoded
            // Synthetic fixture knows the certificate independently.
            val hex = MessageDigest.getInstance("SHA-256").digest(der)
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            return PeerTrustStore(temp.newFolder().toPath()).apply { enroll(der,hex) }
        }
        val clientStore = storeFor(serverIdentity.certificate)
        val serverStore = storeFor(clientIdentity.certificate)
        val clientBinding = requireNotNull(clientStore.bind())
        val serverBinding = requireNotNull(serverStore.bind())
        val source = workspace()
        val target = workspace()
        val data = ByteArray(70_000) { (it % 251).toByte() }
        val receipt = source.stage(UUID.randomUUID(),{ ByteArrayInputStream(data) },data.size.toLong(),data.size.toLong())
        val scope = PeerReadGrant.Scope(receipt.operationId,receipt.evidence.bytes,receipt.evidence.sha256)
        val grant = requireNotNull(PeerReadGrant.issue(session,scope,clientBinding.record.fingerprint(),source))
        val consent = requireNotNull(PeerReceiveConsent.approve(session,scope,serverBinding.record.fingerprint(),target))
        val token = requireNotNull(grant.takeToken())
        val pool = executor()
        try {
            val client = PeerTlsContext.create(clientIdentity,clientBinding)
            val server = PeerTlsContext.create(serverIdentity,serverBinding)
            (server.serverSocketFactory.createServerSocket(0,1,loopback) as SSLServerSocket).use { listener ->
                listener.soTimeout=5_000
                val receiver = pool.submit<PrivateStageReceipt> {
                    PeerTlsTransport.receiveEnrolled(listener.accept() as SSLSocket,
                        serverBinding,consent,target)
                }
                val socket = client.socketFactory.createSocket(loopback,listener.localPort) as SSLSocket
                PeerTlsTransport.sendEnrolled(socket,clientBinding,session,receipt,grant,token,source)
                val retained = receiver.get(15,TimeUnit.SECONDS)
                assertEquals(receipt.evidence,retained.evidence)
                assertEquals(retained,target.revalidate(retained.operationId))
                assertTrue(socket.isClosed)
                assertTrue(clientBinding.isRevoked())
                assertTrue(serverBinding.isRevoked())
                assertTrue(token.all { it == 0.toByte() })
            }
        } finally {
            clientBinding.close(); serverBinding.close(); grant.close(); consent.close()
            token.fill(0); pool.shutdownNow()
        }
    }

    @Test fun preparedSessionsTransferWithExactPeerAndCannotBeReused() {
        val m = material
        fun identity(keys: KeyStore, alias: String) = PeerLocalIdentity.create(
            keys.getKey(alias,password) as java.security.PrivateKey,
            keys.getCertificate(alias) as java.security.cert.X509Certificate)
        fun storeFor(cert: java.security.cert.Certificate): PeerTrustStore {
            val der = cert.encoded
            return PeerTrustStore(temp.newFolder().toPath()).apply {
                enroll(der,MessageDigest.getInstance("SHA-256").digest(der)
                    .joinToString("") { "%02x".format(it.toInt() and 255) })
            }
        }
        val clientStore = storeFor(m.serverKeys.getCertificate("server"))
        val serverStore = storeFor(m.clientKeys.getCertificate("client"))
        val source = workspace()
        val target = workspace()
        val bytes = "prepared-transfer".toByteArray()
        val receipt = source.stage(UUID.randomUUID(),{ ByteArrayInputStream(bytes) },bytes.size.toLong(),bytes.size.toLong())
        val scope = PeerReadGrant.Scope(receipt.operationId,receipt.evidence.bytes,receipt.evidence.sha256)
        val sender = PeerTransferSession.prepareSend(clientStore,identity(m.clientKeys,"client"),
            m.serverPin,session,receipt,source)
        val receiver = PeerTransferSession.prepareReceive(serverStore,identity(m.serverKeys,"server"),
            m.clientPin,session,scope,target)
        val port = java.util.concurrent.CompletableFuture<Int>()
        val announcementClosed = AtomicBoolean(false)
        val pool = executor()
        try {
            val received = pool.submit<PrivateStageReceipt?> {
                receiver.executeAccept(java.net.InetSocketAddress(loopback,0),loopback,
                    advertise={ bound ->
                        assertTrue(bound > 0)
                        AutoCloseable { assertTrue(announcementClosed.compareAndSet(false,true)) }
                    }) {
                    port.complete(it)
                }
            }
            assertNull(sender.executeConnect(java.net.InetSocketAddress(loopback,port.get(5,TimeUnit.SECONDS)),loopback))
            val retained = requireNotNull(received.get(15,TimeUnit.SECONDS))
            assertTrue(announcementClosed.get())
            assertEquals(receipt.evidence,retained.evidence)
            assertEquals(retained,target.revalidate(retained.operationId))
            try { sender.execute { fail("Replay opened socket"); error("unreachable") }; fail("Replay accepted") }
            catch (_: IOException) {}
            try { receiver.execute { fail("Replay opened socket"); error("unreachable") }; fail("Replay accepted") }
            catch (_: IOException) {}
            assertNotNull(clientStore.bind()?.also { it.close() })
            assertNotNull(serverStore.bind()?.also { it.close() })
        } finally { sender.close(); receiver.close(); pool.shutdownNow() }
    }

    @Test fun manualTransferCardBindsBothPeersAndExactManifestWithoutNetwork() {
        val offer = PeerTransferFrame.Message(PeerTransferFrame.Kind.OFFER,session,
            PeerReadGrant.Scope(UUID.randomUUID(),3,"a".repeat(64)))
        val preview = PeerTransferCard.Preview(offer,"1".repeat(64),"2".repeat(64))
        val card = requireNotNull(PeerTransferCard.encode(preview))
        assertEquals(PeerTransferCard.TEXT_SIZE,card.length)
        assertEquals(preview,PeerTransferCard.decode(card))
        assertNull(PeerTransferCard.decode(card+" "))
        assertNull(PeerTransferCard.encode(preview.copy(recipient=preview.sender)))
        assertNull(PeerTransferCard.encode(preview.copy(offer=offer.copy(kind=PeerTransferFrame.Kind.READY))))
        val metadata = requireNotNull(PeerTransferCard.metadata("örnek.txt","text/plain"))
        val named = requireNotNull(PeerTransferCard.named(offer,preview.sender,preview.recipient,metadata))
        val namedCard = requireNotNull(PeerTransferCard.encode(named))
        assertEquals(named,PeerTransferCard.decode(namedCard))
        assertNull(PeerTransferCard.encode(named.copy(metadata=metadata.copy(name="changed.txt"))))
        assertNull(PeerTransferCard.encode(named.copy(offer=named.offer.copy(scope=offer.scope.copy(bytes=4)))))
        assertNull(PeerTransferCard.encode(named.copy(recipient="3".repeat(64))))
        assertNull(PeerTransferCard.metadata("../file.txt","text/plain"))
        assertNull(PeerTransferCard.metadata("file.txt","vnd.android.document/directory"))
        val raw = java.util.Base64.getDecoder().decode(namedCard.substringAfter(':'))
        raw[raw.lastIndex] = 'x'.code.toByte()
        assertNull(PeerTransferCard.decode("FILERION-TRANSFER-2:"+java.util.Base64.getEncoder().encodeToString(raw)))
        assertEquals(loopback,PeerTransferCard.address("127.0.0.1"))
        assertNull(PeerTransferCard.address("127.00.0.1"))
        assertNull(PeerTransferCard.address("8.8.8.8"))
        assertNull(PeerTransferCard.address("localhost"))
        assertEquals(47473,PeerTransferCard.port("47473"))
        assertNull(PeerTransferCard.port("65536"))
        assertNull(PeerTransferCard.port("08080"))
        assertEquals("Filerion-"+session,PeerTransferCard.discoveryName(session))
        assertNotEquals(PeerTransferCard.discoveryName(session),PeerTransferCard.discoveryName(named.offer.session))
        val lan = InetAddress.getByAddress(byteArrayOf(192.toByte(),168.toByte(),1,2))
        assertEquals(java.net.InetSocketAddress(lan,47473),PeerTransferCard.discoveryEndpoint(lan,47473))
        assertNull(PeerTransferCard.discoveryEndpoint(loopback,47473))
        assertNull(PeerTransferCard.discoveryEndpoint(lan,80))
    }

    @Test fun publicPairingCardRoundTripsWithoutGrantingTrust() {
        val m = material
        val der = m.serverKeys.getCertificate("server").encoded
        val card = requireNotNull(PeerPairingCard.encode(der))
        val imported = requireNotNull(PeerPairingCard.decode(card))
        assertArrayEquals(der,imported)
        assertNull(PeerPairingCard.decode(card+"\n"))
        assertNull(PeerPairingCard.decode("FILERION-PEER-2:"+card.substringAfter(':')))
        assertNull(PeerPairingCard.decode("x".repeat(PeerPairingCard.MAX_TEXT+1)))
        val store = PeerTrustStore(temp.newFolder().toPath())
        assertNull(store.bind())
        val expected = m.serverPin.joinToString("") { "%02x".format(it.toInt() and 255) }
        val wrong = m.clientPin.joinToString("") { "%02x".format(it.toInt() and 255) }
        try { store.enroll(imported,wrong); fail("Card granted trust without comparison") }
        catch (_: IOException) {}
        assertNull(store.bind())
        store.enroll(imported,expected)
        assertArrayEquals(m.serverPin,requireNotNull(store.read()).fingerprint())
    }

    @Test fun numericEndpointPolicyRejectsPublicWildcardUnresolvedAndIpv6() {
        fun address(vararg bytes: Int) = InetAddress.getByAddress(bytes.map { it.toByte() }.toByteArray())
        for (valid in listOf(address(10,0,0,1),address(172,16,0,1),address(172,31,0,1),
            address(192,168,1,1),address(169,254,1,1),loopback))
            assertTrue(PeerSocketOpening.localAddress(valid))
        for (invalid in listOf(address(0,0,0,0),address(8,8,8,8),address(172,32,0,1),
            address(224,0,0,1),InetAddress.getByAddress(ByteArray(16))))
            assertFalse(PeerSocketOpening.localAddress(invalid))
        val context = SSLContext.getDefault()
        for (endpoint in listOf(java.net.InetSocketAddress.createUnresolved("fixture.invalid",443),
            java.net.InetSocketAddress(address(8,8,8,8),443),java.net.InetSocketAddress(loopback,0))) {
            try { PeerSocketOpening.connect(context,endpoint) { fail("Invalid endpoint reached socket opening"); false }
                fail("Invalid endpoint accepted") } catch (_: IOException) {}
        }
        try {
            PeerSocketOpening.connect(context,java.net.InetSocketAddress(loopback,443),address(8,8,8,8)) {
                fail("Invalid source reached socket opening"); false
            }
            fail("Invalid source accepted")
        } catch (_: IOException) {}
        try {
            PeerSocketOpening.accept(context,java.net.InetSocketAddress(address(0,0,0,0),0),loopback,{ false }) {
                fail("Wildcard listener opened")
            }
            fail("Wildcard bind accepted")
        } catch (_: IOException) {}
    }

    @Test fun cancelledOneShotListenerClosesBoundPort() {
        val stop = AtomicBoolean(false)
        val announcementClosed = AtomicBoolean(false)
        var port = 0
        try {
            PeerSocketOpening.accept(SSLContext.getDefault(),java.net.InetSocketAddress(loopback,0),
                loopback,stop::get,advertise={ bound ->
                    assertTrue(bound > 0)
                    AutoCloseable { assertTrue(announcementClosed.compareAndSet(false,true)) }
                }) { selected ->
                port = selected
                stop.set(true)
            }
            fail("Cancelled accept succeeded")
        } catch (_: StagedCopy.Cancelled) {}
        assertTrue(port > 0)
        assertTrue(announcementClosed.get())
        java.net.ServerSocket().use { probe ->
            probe.bind(java.net.InetSocketAddress(loopback,port))
            assertTrue(probe.isBound)
        }
    }

    @Test fun preparedSessionRejectsWrongPeerExpiredApprovalAndConnectFailure() {
        val m = material
        val identity = PeerLocalIdentity.create(
            m.clientKeys.getKey("client",password) as java.security.PrivateKey,
            m.clientKeys.getCertificate("client") as java.security.cert.X509Certificate)
        val store = PeerTrustStore(temp.newFolder().toPath())
        val der = m.serverKeys.getCertificate("server").encoded
        store.enroll(der,m.serverPin.joinToString("") { "%02x".format(it.toInt() and 255) })
        val source = workspace()
        val receipt = source.stage(UUID.randomUUID(),{ ByteArrayInputStream(byteArrayOf(1)) },1,1)
        try {
            PeerTransferSession.prepareSend(store,identity,m.clientPin,session,receipt,source)
            fail("Wrong peer accepted")
        } catch (_: IOException) {}
        var now = 0L
        val expired = PeerTransferSession.prepareSend(store,identity,m.serverPin,session,receipt,source) { now }
        now = PeerReadGrant.LIFETIME_NANOS
        try { expired.execute { fail("Expired approval opened socket"); error("unreachable") }; fail("Expired approval accepted") }
        catch (_: IOException) {}
        val failed = PeerTransferSession.prepareSend(store,identity,m.serverPin,session,receipt,source)
        try { failed.execute { throw IOException("Fixture connect failure") }; fail("Failure ignored") }
        catch (_: IOException) {}
        assertNotNull(store.bind()?.also { it.close() })
        val stopped = PeerTransferSession.prepareSend(store,identity,m.serverPin,session,receipt,source)
        try {
            stopped.executeAccept(java.net.InetSocketAddress(loopback,0),loopback,{ true }) {
                fail("Cancelled session opened listener")
            }
            fail("External cancellation ignored")
        } catch (_: StagedCopy.Cancelled) {}
        assertNotNull(store.bind()?.also { it.close() })
        val revoked = PeerTransferSession.prepareSend(store,identity,m.serverPin,session,receipt,source)
        assertTrue(store.forget(m.serverPin))
        try { revoked.execute { fail("Revoked approval opened socket"); error("unreachable") }; fail("Revoked approval accepted") }
        catch (_: IOException) {}
    }

    @Test fun revokedBindingDisablesPreviouslyCreatedKeyManager() {
        val m = material
        val identity = PeerLocalIdentity.create(
            m.clientKeys.getKey("client",password) as java.security.PrivateKey,
            m.clientKeys.getCertificate("client") as java.security.cert.X509Certificate)
        val store = PeerTrustStore(temp.newFolder().toPath())
        val der = m.serverKeys.getCertificate("server").encoded
        val hex = m.serverPin.joinToString("") { "%02x".format(it.toInt() and 255) }
        store.enroll(der,hex)
        val binding = requireNotNull(store.bind())
        try {
            val manager = identity.manager(binding)
            val alias = requireNotNull(manager.chooseClientAlias(arrayOf("RSA"),null,null))
            assertNotNull(manager.getPrivateKey(alias))
            assertTrue(store.forget(m.serverPin))
            assertNull(manager.getClientAliases("RSA",null))
            assertNull(manager.getServerAliases("RSA",null))
            assertNull(manager.chooseClientAlias(arrayOf("RSA"),null,null))
            assertNull(manager.chooseServerAlias("RSA",null,null))
            assertNull(manager.chooseEngineClientAlias(arrayOf("RSA"),null,null))
            assertNull(manager.chooseEngineServerAlias("RSA",null,null))
            assertNull(manager.getCertificateChain(alias))
            assertNull(manager.getPrivateKey(alias))
        } finally { binding.close() }
    }

    @Test fun enrolledContextsMutuallyAuthenticateWithoutDefaultTrust() {
        val m = material
        val clientCert = m.clientKeys.getCertificate("client") as java.security.cert.X509Certificate
        val serverCert = m.serverKeys.getCertificate("server") as java.security.cert.X509Certificate
        val client = PeerTlsContext.create(m.clientKeys,password,serverCert,m.serverPin)
        val server = PeerTlsContext.create(m.serverKeys,password,clientCert,m.clientPin)
        val pool = executor()
        try {
            (server.serverSocketFactory.createServerSocket(0,1,loopback) as SSLServerSocket).use { listener ->
                listener.soTimeout=5_000
                val remote = pool.submit<Int> {
                    (listener.accept() as SSLSocket).use { socket ->
                        socket.needClientAuth = true
                        socket.enabledProtocols = arrayOf("TLSv1.3")
                        socket.soTimeout=5_000
                        socket.startHandshake()
                        assertEquals("TLSv1.3",socket.session.protocol)
                        socket.inputStream.read()
                    }
                }
                (client.socketFactory.createSocket(loopback,listener.localPort) as SSLSocket).use { socket ->
                    socket.enabledProtocols = arrayOf("TLSv1.3")
                    socket.soTimeout=5_000
                    socket.startHandshake()
                    socket.outputStream.write(42)
                    socket.outputStream.flush()
                    assertEquals(42,remote.get(10,TimeUnit.SECONDS).toInt())
                }
            }
        } finally { pool.shutdownNow() }
    }

    @Test fun contextRejectsWrongPinSelfIdentityAndAmbiguousKeyInventory() {
        val m = material
        val clientCert = m.clientKeys.getCertificate("client") as java.security.cert.X509Certificate
        val serverCert = m.serverKeys.getCertificate("server") as java.security.cert.X509Certificate
        fun denied(action: () -> Unit) {
            try { action(); fail("Expected context rejection") } catch (_: IOException) {}
        }
        denied { PeerTlsContext.create(m.clientKeys,password,serverCert,m.clientPin) }
        denied { PeerTlsContext.create(m.clientKeys,password,clientCert,m.clientPin) }
        denied { PeerTlsContext.create(m.clientKeys,password,serverCert,ByteArray(31)) }
        val wrongPassword = "wrong".toCharArray()
        try {
            denied { PeerTlsContext.create(m.clientKeys,wrongPassword,serverCert,m.serverPin) }
        } finally { wrongPassword.fill('\u0000') }
        m.clientKeys.setCertificateEntry("extra",serverCert)
        denied { PeerTlsContext.create(m.clientKeys,password,serverCert,m.serverPin) }
    }

    @Test fun mutuallyAuthenticatedPinnedTlsTransfersExactPrivateSnapshot() {
        val m = material
        val source = workspace()
        val target = workspace()
        val data = ByteArray(140_000) { (it % 251).toByte() }
        val original = source.stage(UUID.randomUUID(),{ ByteArrayInputStream(data) },data.size.toLong(),data.size.toLong())
        val scope = PeerReadGrant.Scope(original.operationId,original.evidence.bytes,original.evidence.sha256)
        val grant = requireNotNull(PeerReadGrant.issue(session,scope,m.serverPin,source))
        val consent = requireNotNull(PeerReceiveConsent.approve(session,scope,m.clientPin,target))
        val token = requireNotNull(grant.takeToken())
        val pool = executor()
        try {
            listener().use { listener ->
                val receiver = pool.submit<PrivateStageReceipt> {
                    PeerTlsTransport.receive(listener.accept() as SSLSocket,m.clientPin,consent,target)
                }
                val socket = m.client.socketFactory.createSocket(loopback,listener.localPort) as SSLSocket
                PeerTlsTransport.send(socket,m.serverPin,session,original,grant,token,source)
                assertTrue(socket.isClosed)
                val receipt = receiver.get(15,TimeUnit.SECONDS)
                assertEquals(original.evidence,receipt.evidence)
                assertEquals(receipt,target.revalidate(receipt.operationId))
                assertEquals(original,source.revalidate(original.operationId))
                assertTrue(token.all { it == 0.toByte() })
            }
        } finally { pool.shutdownNow(); grant.close(); consent.close(); token.fill(0) }
    }

    @Test fun trustedCertificateWithWrongEnrolledPinCannotExchangeApplicationData() {
        val m = material
        val source = workspace()
        val original = source.stage(UUID.randomUUID(),{ ByteArrayInputStream(byteArrayOf(1)) },1,1)
        val scope = PeerReadGrant.Scope(original.operationId,original.evidence.bytes,original.evidence.sha256)
        val wrongPin = m.serverPin.copyOf().apply { this[0] = (this[0].toInt() xor 1).toByte() }
        val grant = requireNotNull(PeerReadGrant.issue(session,scope,wrongPin,source))
        val token = requireNotNull(grant.takeToken())
        val pool = executor()
        try {
            listener().use { listener ->
                val observer = pool.submit<Int> {
                    (listener.accept() as SSLSocket).use { socket ->
                        socket.needClientAuth = true
                        socket.soTimeout = 5_000
                        socket.startHandshake()
                        try { socket.inputStream.read() } catch (_: IOException) { -1 }
                    }
                }
                val socket = m.client.socketFactory.createSocket(loopback,listener.localPort) as SSLSocket
                val sender = pool.submit { PeerTlsTransport.send(socket,wrongPin,session,original,grant,token,source) }
                rejected(sender)
                assertEquals(-1,observer.get(10,TimeUnit.SECONDS).toInt())
                assertTrue(socket.isClosed)
                assertTrue(token.all { it == 0.toByte() })
            }
        } finally { pool.shutdownNow(); grant.close(); token.fill(0) }
    }

    @Test fun missingClientCertificateRejectsBeforeReceiverStage() {
        val m = material
        val targetRoot = temp.newFolder().toPath()
        val target = PrivateCopyStager(targetRoot)
        val scope = PeerReadGrant.Scope(UUID.randomUUID(),0,
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
        val consent = requireNotNull(PeerReceiveConsent.approve(session,scope,m.clientPin,target))
        val pool = executor()
        try {
            listener().use { listener ->
                val receiver = pool.submit<PrivateStageReceipt> {
                    PeerTlsTransport.receive(listener.accept() as SSLSocket,m.clientPin,consent,target)
                }
                (m.noClientKey.socketFactory.createSocket(loopback,listener.localPort) as SSLSocket).use { socket ->
                    socket.soTimeout=5_000
                    try { socket.startHandshake(); socket.inputStream.read() } catch (_: IOException) {}
                }
                rejected(receiver)
                assertEquals(0L,Files.list(targetRoot).use { it.count() })
            }
        } finally { pool.shutdownNow(); consent.close() }
    }

    @Test fun directGrantRevocationClosesSocketWhileWaitingForReady() {
        val m = material
        val source = workspace()
        val receipt = source.stage(UUID.randomUUID(),{ ByteArrayInputStream(byteArrayOf(1)) },1,1)
        val scope = PeerReadGrant.Scope(receipt.operationId,receipt.evidence.bytes,receipt.evidence.sha256)
        val grant = requireNotNull(PeerReadGrant.issue(session,scope,m.serverPin,source))
        val token = requireNotNull(grant.takeToken())
        val offered = CountDownLatch(1)
        val pool = executor()
        try {
            listener().use { listener ->
                val observer = pool.submit<Int> {
                    (listener.accept() as SSLSocket).use { socket ->
                        socket.needClientAuth=true
                        socket.soTimeout=10_000
                        socket.startHandshake()
                        val offer = socket.inputStream.readNBytes(PeerTransferFrame.SIZE)
                        assertEquals(PeerTransferFrame.Kind.OFFER,PeerTransferFrame.decode(offer)?.kind)
                        offered.countDown()
                        try { socket.inputStream.read() } catch (_: IOException) { -1 }
                    }
                }
                val socket = m.client.socketFactory.createSocket(loopback,listener.localPort) as SSLSocket
                val sender = pool.submit {
                    PeerTlsTransport.send(socket,m.serverPin,session,receipt,grant,token,source)
                }
                assertTrue(offered.await(10,TimeUnit.SECONDS))
                grant.close()
                try { sender.get(3,TimeUnit.SECONDS); fail("Expected revoked TLS send") }
                catch (e: ExecutionException) { assertTrue(e.cause is StagedCopy.Cancelled) }
                assertTrue(socket.isClosed)
                assertEquals(-1,observer.get(5,TimeUnit.SECONDS).toInt())
                assertEquals(receipt,source.revalidate(receipt.operationId))
                assertTrue(token.all { it == 0.toByte() })
            }
        } finally { grant.close(); token.fill(0); pool.shutdownNow() }
    }

    @Test fun originalConsentExpiryClosesSocketBeforeOfferArrives() {
        val m = material
        val scope = PeerReadGrant.Scope(UUID.randomUUID(),0,
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
        val time = java.util.concurrent.atomic.AtomicLong(0)
        val targetRoot = temp.newFolder().toPath()
        val target = PrivateCopyStager(targetRoot)
        val consent = requireNotNull(PeerReceiveConsent.approve(session,scope,m.serverPin,target,time::get))
        val handshake = CountDownLatch(1)
        val pool = executor()
        try {
            listener().use { listener ->
                val observer = pool.submit {
                    (listener.accept() as SSLSocket).use { socket ->
                        socket.needClientAuth=true
                        socket.soTimeout=10_000
                        socket.startHandshake()
                        handshake.countDown()
                        try { socket.inputStream.read() } catch (_: IOException) {}
                    }
                }
                val socket = m.client.socketFactory.createSocket(loopback,listener.localPort) as SSLSocket
                val receiver = pool.submit<PrivateStageReceipt> {
                    PeerTlsTransport.receive(socket,m.serverPin,consent,target)
                }
                assertTrue(handshake.await(10,TimeUnit.SECONDS))
                time.set(PeerReadGrant.LIFETIME_NANOS)
                try { receiver.get(3,TimeUnit.SECONDS); fail("Expected expired TLS receive") }
                catch (e: ExecutionException) { assertTrue(e.cause is StagedCopy.Cancelled) }
                assertTrue(socket.isClosed)
                assertEquals(0L,Files.list(targetRoot).use { it.count() })
                observer.get(5,TimeUnit.SECONDS)
            }
        } finally { consent.close(); pool.shutdownNow() }
    }

    @Test fun processCapacityRejectsThirdExchangeAndRecoversAfterCleanup() {
        val m = material
        val scope = PeerReadGrant.Scope(UUID.randomUUID(),0,
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
        val pool = Executors.newFixedThreadPool(4) { task ->
            Thread(task,"peer-capacity-fixture").apply { isDaemon = true }
        }
        val ready = CountDownLatch(2)
        val stop = AtomicBoolean(false)
        val targets = List(2) { workspace() }
        val consents = List(2) { i ->
            requireNotNull(PeerReceiveConsent.approve(session,scope,m.serverPin,targets[i]))
        }
        val sockets = mutableListOf<SSLSocket>()
        try {
            listener().use { first ->
                listener().use { second ->
                    val observers = listOf(first,second).map { listener ->
                        pool.submit {
                            (listener.accept() as SSLSocket).use { socket ->
                                socket.needClientAuth=true
                                socket.soTimeout=10_000
                                socket.startHandshake()
                                ready.countDown()
                                try { socket.inputStream.read() } catch (_: IOException) {}
                            }
                        }
                    }
                    val receivers = listOf(first,second).mapIndexed { i,listener ->
                        val socket = m.client.socketFactory.createSocket(loopback,listener.localPort) as SSLSocket
                        sockets.add(socket)
                        val target = targets[i]
                        pool.submit<PrivateStageReceipt> {
                            PeerTlsTransport.receive(socket,m.serverPin,consents[i],target,stop::get)
                        }
                    }
                    assertTrue(ready.await(10,TimeUnit.SECONDS))
                    listener().use { third ->
                        val socket = m.client.socketFactory.createSocket(loopback,third.localPort) as SSLSocket
                        sockets.add(socket)
                        val target = workspace()
                        val consent = requireNotNull(PeerReceiveConsent.approve(session,scope,m.serverPin,target))
                        try {
                            PeerTlsTransport.receive(socket,m.serverPin,consent,target)
                            fail("Expected capacity rejection")
                        } catch (e: IOException) {
                            assertEquals("Peer TLS capacity exhausted",e.message)
                        } finally { consent.close() }
                        assertTrue(socket.isClosed)
                    }
                    stop.set(true)
                    for (receiver in receivers) rejected(receiver)
                    for (observer in observers) observer.get(5,TimeUnit.SECONDS)
                    assertTrue(sockets.all { it.isClosed })
                }
            }
            // Both slots must be available for another authenticated exchange.
            val source = workspace()
            val target = workspace()
            val receipt = source.stage(UUID.randomUUID(),{ ByteArrayInputStream(ByteArray(0)) },0,0)
            val next = PeerReadGrant.Scope(receipt.operationId,receipt.evidence.bytes,receipt.evidence.sha256)
            val grant = requireNotNull(PeerReadGrant.issue(session,next,m.serverPin,source))
            val consent = requireNotNull(PeerReceiveConsent.approve(session,next,m.clientPin,target))
            val token = requireNotNull(grant.takeToken())
            try {
                listener().use { listener ->
                    val receiver = pool.submit<PrivateStageReceipt> {
                        PeerTlsTransport.receive(listener.accept() as SSLSocket,m.clientPin,consent,target)
                    }
                    val socket = m.client.socketFactory.createSocket(loopback,listener.localPort) as SSLSocket
                    sockets.add(socket)
                    PeerTlsTransport.send(socket,m.serverPin,session,receipt,grant,token,source)
                    assertEquals(receipt.evidence,receiver.get(15,TimeUnit.SECONDS).evidence)
                }
            } finally { grant.close(); consent.close(); token.fill(0) }
        } finally {
            stop.set(true)
            for (consent in consents) consent.close()
            for (socket in sockets) try { socket.close() } catch (_: IOException) {}
            pool.shutdownNow()
        }
    }

    @Test fun cancellationClosesSocketWhileWaitingForPeerFrame() {
        val m = material
        val scope = PeerReadGrant.Scope(UUID.randomUUID(),0,
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
        val target = workspace()
        val consent = requireNotNull(PeerReceiveConsent.approve(session,scope,m.serverPin,target))
        val stop = AtomicBoolean(false)
        val handshake = CountDownLatch(1)
        val pool = executor()
        try {
            listener().use { listener ->
                val observer = pool.submit {
                    (listener.accept() as SSLSocket).use { socket ->
                        socket.needClientAuth=true
                        socket.soTimeout=5_000
                        socket.startHandshake()
                        handshake.countDown()
                        try { socket.inputStream.read() } catch (_: IOException) {}
                    }
                }
                val socket = m.client.socketFactory.createSocket(loopback,listener.localPort) as SSLSocket
                val receiver = pool.submit<PrivateStageReceipt> {
                    PeerTlsTransport.receive(socket,m.serverPin,consent,target,stop::get)
                }
                assertTrue(handshake.await(10,TimeUnit.SECONDS))
                stop.set(true)
                try { receiver.get(3,TimeUnit.SECONDS); fail("Expected cancelled TLS exchange") }
                catch (e: ExecutionException) { assertTrue(e.cause is StagedCopy.Cancelled) }
                assertTrue(socket.isClosed)
                observer.get(5,TimeUnit.SECONDS)
            }
        } finally { stop.set(true); pool.shutdownNow(); consent.close() }
    }
}
