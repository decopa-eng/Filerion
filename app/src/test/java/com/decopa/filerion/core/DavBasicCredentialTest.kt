package com.decopa.filerion.core

import java.io.IOException
import java.net.URI
import org.junit.Assert.*
import org.junit.Test

class DavBasicCredentialTest {
    private val endpoint = requireNotNull(HttpsEndpoint.parse("https://nas.example"))
    private val folder = listOf("root")
    private val target = requireNotNull(endpoint.resource(folder,true))
    private fun credential(user: String = "user", pass: String = "pass") =
        requireNotNull(DavBasicCredential.create(endpoint,folder,user.toCharArray(),pass.toCharArray()))
    private fun reject(action: () -> Unit) {
        try { action() } catch (e: IOException) { assertNull(e.cause); return }
        fail("Expected IOException")
    }
    private val xml = """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/root/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>""".toByteArray()
    private fun reply(req: DavPropfindRequest) = DavPropfindResponse(req.uri,207,"application/xml",xml)

    @Test fun exactBasicEncodingAndOneShot() {
        val c = credential("Aladdin","open sesame")
        assertTrue(c.tryClaim())
        assertEquals("Basic QWxhZGRpbjpvcGVuIHNlc2FtZQ==",c.take(target))
        assertTrue(c.wasConsumed())
        assertFalse(c.permits(target))
        reject { c.take(target) }
    }
    @Test fun originAndPathAndCollectionAreBound() {
        for (url in listOf("https://other.example/root/","https://nas.example:8443/root/",
            "https://nas.example/root","https://nas.example/root/sub/","https://nas.example/root/?x=1",
            "http://nas.example/root/")) {
            val c = credential()
            assertTrue(c.tryClaim())
            assertFalse(c.permits(URI(url)))
            reject { c.take(URI(url)) }
            reject { c.take(target) }
        }
    }
    @Test fun rejectsInvalidAndOverlongCredentials() {
        for (u in listOf("", "a:b", "a\r\nb", "Türk", "a".repeat(129)))
            assertNull(DavBasicCredential.create(endpoint,folder,u.toCharArray(),"p".toCharArray()))
        for (v in listOf("", "p\u0000", "p\u007f", "ş", "p".repeat(513)))
            assertNull(DavBasicCredential.create(endpoint,folder,"u".toCharArray(),v.toCharArray()))
        assertNotNull(DavBasicCredential.create(endpoint,folder,"a".repeat(128).toCharArray(),"p".repeat(512).toCharArray())?.also { it.close() })
    }
    @Test fun passwordMayContainColonAndInputCopiesAreIndependent() {
        val u = "a".toCharArray()
        val p = "b:c".toCharArray()
        val c = requireNotNull(DavBasicCredential.create(endpoint,folder,u,p))
        u.fill('x'); p.fill('x')
        assertTrue(c.tryClaim())
        assertEquals("Basic YTpiOmM=",c.take(target))
    }
    @Test fun closedCredentialNeverReopensAndDoesNotPrintSecret() {
        val c = credential("privateUser","privatePassword")
        assertEquals("DavBasicCredential(redacted)",c.toString())
        val request = DavPropfindRequest(target,c)
        assertEquals("DavPropfindRequest(redacted)",request.toString())
        c.close(); c.close()
        assertFalse(c.wasConsumed())
        reject { request.takeBasicAuthorization() }
    }
    @Test fun explicitAuthenticatedListingConsumesOnce() {
        val c = credential()
        val client = DavFolderClient { req,_ ->
            assertEquals("Basic dXNlcjpwYXNz",req.takeBasicAuthorization())
            reply(req)
        }
        assertTrue(client.listAuthenticated(endpoint,folder,c).complete)
        reject { client.listAuthenticated(endpoint,folder,c) }
    }
    @Test fun anonymousAndIgnoredCredentialsAreNotConfused() {
        val c = credential()
        val client = DavFolderClient { req,_ -> reply(req) }
        reject { client.listAuthenticated(endpoint,folder,c) }
        reject { c.take(target) }
        assertTrue(DavFolderClient { req,_ ->
            assertNull(req.takeBasicAuthorization()); reply(req)
        }.list(endpoint,folder).complete)
    }
    @Test fun mismatchAndCancellationCloseBeforeTransport() {
        val client = DavFolderClient { _,_ -> error("Must not call") }
        val c = credential()
        reject { client.listAuthenticated(endpoint,listOf("other"),c) }
        reject { c.take(target) }
        val d = credential()
        reject { client.listAuthenticated(endpoint,folder,d) { true } }
        reject { d.take(target) }
    }
    @Test fun challengeAndTransportFailureDoNotRetryOrExposeSecret() {
        val c = credential()
        var calls = 0
        reject { DavFolderClient { req,_ ->
            calls++; req.takeBasicAuthorization(); reply(req).copy(status=401)
        }.listAuthenticated(endpoint,folder,c) }
        assertEquals(1,calls)
        reject { c.take(target) }
        val d = credential()
        try {
            DavFolderClient { _,_ -> throw IOException("privatePassword") }.listAuthenticated(endpoint,folder,d)
            fail("Expected IOException")
        } catch (e: IOException) { assertEquals("WebDAV listing request failed",e.message); assertNull(e.cause) }
        reject { d.take(target) }
    }
    @Test fun unclaimedCredentialCannotExposeHeader() {
        val c = credential()
        reject { c.take(target) }
        assertFalse(c.tryClaim())
        assertFalse(c.wasConsumed())
    }
    @Test fun competingListingCannotClaimOrInvalidateFirst() {
        val c = credential()
        val competitor = DavFolderClient { _,_ -> error("Must not call") }
        val first = DavFolderClient { req,_ ->
            reject { competitor.listAuthenticated(endpoint,folder,c) }
            assertEquals("Basic dXNlcjpwYXNz",req.takeBasicAuthorization())
            reply(req)
        }
        assertTrue(first.listAuthenticated(endpoint,folder,c).complete)
        assertFalse(c.tryClaim())
    }
    @Test fun invalidFolderAndMutableFolderAreSafe() {
        assertNull(DavBasicCredential.create(endpoint,listOf(".."),"u".toCharArray(),"p".toCharArray()))
        assertNull(DavBasicCredential.create(endpoint,List(33) { "a" },"u".toCharArray(),"p".toCharArray()))
        val path = mutableListOf("root")
        val c = requireNotNull(DavBasicCredential.create(endpoint,path,"u".toCharArray(),"p".toCharArray()))
        path[0] = "other"
        assertTrue(c.permits(target))
        c.close()
    }
}
