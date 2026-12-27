package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class HttpsEndpointTest {
    private fun endpoint(s: String = "https://nas.example") = requireNotNull(HttpsEndpoint.parse(s))

    @Test fun canonicalOriginAndDefaultPort() {
        val a = endpoint("HTTPS://NAS.Example/")
        assertEquals("nas.example",a.host)
        assertEquals(443,a.port)
        assertTrue(a.sameOrigin(endpoint("https://nas.example:443")))
        assertFalse(a.sameOrigin(endpoint("https://nas.example:8443")))
        assertFalse(a.sameOrigin(endpoint("https://other.example")))
    }

    @Test fun acceptsLocalDnsAndCanonicalIpv4WithoutResolution() {
        assertEquals("nas",endpoint("https://nas").host)
        assertEquals("192.168.1.20",endpoint("https://192.168.1.20:8443").host)
        assertEquals(8443,endpoint("https://192.168.1.20:8443").port)
    }

    @Test fun rejectsPlaintextCredentialsAndDecoratedOrigins() {
        for (bad in listOf("http://nas.example","ftp://nas.example","https://u:p@nas.example",
            "https://nas.example/path","https://nas.example/?token=x","https://nas.example/#fragment",
            "https://nas.example/%2f","https://nas.example\\evil"," https://nas.example",
            "https://nas.example\n","https:opaque")) assertNull(bad,HttpsEndpoint.parse(bad))
    }

    @Test fun rejectsAmbiguousHostsAndPorts() {
        for (bad in listOf("https://127.1","https://127.000.0.1","https://256.0.0.1",
            "https://2130706433","https://0x7f000001","https://nas.example.",
            "https://-nas.example","https://nas.example:","https://nas.example:0443",
            "https://nas.example:0","https://nas.example:65536","https://nas.example:-1",
            "https://[::1]","https://örnek.example")) assertNull(bad,HttpsEndpoint.parse(bad))
    }

    @Test fun resourceEncodesUnicodeAndSpacesWithoutOriginChange() {
        val uri = requireNotNull(endpoint("https://nas.example:8443").resource(listOf("Türkçe dosya","a+b.txt"),false))
        assertEquals("https",uri.scheme)
        assertEquals("nas.example",uri.host)
        assertEquals(8443,uri.port)
        assertEquals("/Türkçe dosya/a+b.txt",uri.path)
        assertEquals("https://nas.example:8443/T%C3%BCrk%C3%A7e%20dosya/a+b.txt",uri.toASCIIString())
        assertNull(uri.rawQuery)
        assertNull(uri.rawFragment)
    }

    @Test fun collectionAndFileSyntaxIsExplicit() {
        val e = endpoint()
        assertEquals("https://nas.example/",e.resource(emptyList(),true).toString())
        assertEquals("/folder/",e.resource(listOf("folder"),true)?.path)
        assertEquals("/folder",e.resource(listOf("folder"),false)?.path)
        assertNull(e.resource(emptyList(),false))
    }

    @Test fun rejectsTraversalSeparatorsAndDoubleEncoding() {
        val e = endpoint()
        for (bad in listOf("",".","..","a/b","a\\b","%2e%2e","%252f","https://evil",
            "a?b","a#b".replace("#","%23"),"a\u202e","／","CON")) {
            assertNull(bad,e.resource(listOf("root",bad),false))
        }
    }

    @Test fun pathDepthAndEncodedLengthAreBounded() {
        val e = endpoint()
        assertNotNull(e.resource(List(32) {"a"},true))
        assertNull(e.resource(List(33) {"a"},true))
        assertNull(e.resource(List(32) {"中".repeat(85)},true))
        assertNull(e.resource(listOf("a".repeat(256)),false))
    }

    @Test fun hashCharacterIsEncodedNotAFragment() {
        val u = requireNotNull(endpoint().resource(listOf("a#b"),false))
        assertEquals("/a%23b",u.rawPath)
        assertEquals("/a#b",u.path)
        assertNull(u.rawFragment)
    }

    @Test fun compatibilityPercentCannotBecomeEncodedEscape() {
        assertNull(endpoint().resource(listOf("％2e％2e"),false))
    }

    @Test fun sftpApprovalSeparatesOriginRootAccountAndExactHostKey() {
        val wire = ByteArray(64) { it.toByte() }
        val fingerprint = "SHA256:"+java.util.Base64.getEncoder().withoutPadding()
            .encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(wire))
        fun spec(origin: String = "sftp://NAS.Example", folder: String = "/files",
                 user: String = "test-user", pin: String = fingerprint) =
            SftpConnectionSpec.create(origin,user,folder,pin)
        val approved = requireNotNull(spec())
        assertEquals("nas.example",approved.host)
        assertEquals(22,approved.port)
        assertEquals("a",requireNotNull(spec(origin="sftp://a")).host)
        assertEquals("/files/örnek.txt",approved.resource(listOf("örnek.txt"),false))
        assertNull(approved.resource(listOf(".."),false))
        assertNull(approved.resource(listOf("a/b"),false))
        assertNull(approved.resource(emptyList(),false))
        assertTrue(approved.matchesHostKey(wire))
        assertFalse(approved.matchesHostKey(wire.copyOf().apply { this[0]=1 }))
        assertFalse(approved.matchesHostKey(ByteArray(8193)))
        assertEquals("SftpConnectionSpec(redacted)",approved.toString())
        for (origin in listOf("ssh://nas.example","ftp://nas.example","sftp://u:p@nas.example",
            "sftp://nas.example/root","sftp://nas.example:022","sftp://nas.example?x=y"))
            assertNull(spec(origin=origin))
        assertNull(spec(folder="/a/../b"))
        assertNull(spec(user="user\n"))
        assertNull(spec(pin=fingerprint+"="))
        assertNull(spec(pin="accept-any"))
    }

    @Test fun explicitFtpsApprovalRejectsPlaintextAndCommandInjection() {
        val spec=requireNotNull(FtpsConnectionSpec.create("ftps://NAS.Example","reader","/files"))
        assertEquals("nas.example",spec.host)
        assertEquals(21,spec.port)
        assertEquals("/files/örnek.txt",spec.resource(listOf("örnek.txt"),false))
        for (origin in listOf("ftp://nas.example","sftp://nas.example","ftps://u:p@nas.example",
            "ftps://nas.example/files","ftps://nas.example:021","ftps://nas.example?auth=x"))
            assertNull(FtpsConnectionSpec.create(origin,"reader","/files"))
        assertNull(FtpsConnectionSpec.create("ftps://nas.example","a\r\nPASS b","/"))
        assertNull(FtpsConnectionSpec.create("ftps://nas.example","reader","/a/../b"))
        assertNull(spec.resource(listOf("file\r\nDELE x"),false))
        assertNull(spec.resource(listOf("a/b"),false))
        assertNull(spec.resource(listOf("％2f"),false))
        assertEquals("FtpsConnectionSpec(redacted)",spec.toString())
    }

    @Test fun smbApprovalSeparatesShareAndRejectsAdministrativeOrAmbiguousPaths() {
        fun spec(origin: String="smb://NAS.Example", share: String="Documents",
                 domain: String="WORKGROUP", user: String="reader", folder: String="/files") =
            SmbConnectionSpec.create(origin,share,domain,user,folder)
        val approved=requireNotNull(spec())
        assertEquals("nas.example",approved.host)
        assertEquals(445,approved.port)
        assertEquals("Documents",approved.share)
        assertEquals("files\\örnek.txt",approved.resource(listOf("örnek.txt"),false))
        assertEquals("",spec(folder="/")?.resource(emptyList(),true))
        assertNull(spec(folder="/")?.resource(emptyList(),false))
        for (origin in listOf("smb1://nas.example","smb://u:p@nas.example","smb://nas.example/share",
            "smb://nas.example:139","smb://nas.example:0445"))
            assertNull(spec(origin=origin))
        for (share in listOf("IPC$","ADMIN$","C$","hidden＄","a/b","a\\b",".."))
            assertNull(spec(share=share))
        for (path in listOf("..","a:b","a/b","a\\b","％2f","CON"))
            assertNull(approved.resource(listOf(path),false))
        assertNull(spec(user="guest"))
        assertNull(spec(user="anonymous@domain"))
        assertNull(spec(domain="a\\b"))
        assertNull(spec(folder="/a//b"))
        assertEquals("SmbConnectionSpec(redacted)",approved.toString())
    }

    @Test fun endpointLengthAndControlCharactersRejected() {
        assertNull(HttpsEndpoint.parse("https://"+"a".repeat(510)))
        assertNull(HttpsEndpoint.parse("https://nas.example\t"))
        assertNull(HttpsEndpoint.parse("https://nas.example%00"))
    }
}
