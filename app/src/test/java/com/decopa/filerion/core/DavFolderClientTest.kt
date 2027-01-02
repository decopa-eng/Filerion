package com.decopa.filerion.core

import java.io.IOException
import java.io.InterruptedIOException
import java.net.URI
import org.junit.Assert.*
import org.junit.Test

class DavFolderClientTest {
    private val endpoint = requireNotNull(HttpsEndpoint.parse("https://nas.example:8443"))
    private val xml = """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/root/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response><d:response><d:href>/root/a</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>3</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>""".toByteArray()
    private fun response(req: DavPropfindRequest) = DavPropfindResponse(req.uri,207,"application/xml; charset=UTF-8",xml)
    private fun reject(action: () -> Unit) {
        try { action() } catch (e: IOException) { assertNull(e.cause); return }
        fail("Expected IOException")
    }
    @Test fun exactRequestAndListing() {
        val result = DavFolderClient { req, _ ->
            assertEquals("https://nas.example:8443/root/",req.uri.toASCIIString())
            assertEquals("PROPFIND",req.method)
            assertEquals("1",req.depth)
            assertEquals("identity",req.acceptEncoding)
            assertEquals("application/xml; charset=UTF-8",req.contentType)
            assertEquals("application/xml, text/xml",req.accept)
            assertEquals(1024*1024,req.maxResponseBytes)
            val body = req.body().toString(Charsets.UTF_8)
            assertTrue(body.contains("<d:resourcetype/>"))
            assertTrue(body.contains("<d:getcontentlength/>"))
            assertTrue(body.contains("<d:getetag/>"))
            assertFalse(body.contains("allprop"))
            req.body().fill(0)
            assertEquals(body,req.body().toString(Charsets.UTF_8))
            response(req)
        }.list(endpoint,listOf("root"))
        assertTrue(result.complete)
        assertEquals("a",result.entries.single().name)
        assertEquals(3L,result.entries.single().bytes)
    }
    @Test fun noNetworkCallForInvalidPathOrCancelledRequest() {
        val c = DavFolderClient { _,_ -> error("Must not execute") }
        reject { c.list(endpoint,listOf("..")) }
        reject { c.list(endpoint,List(33) {"a"}) }
        reject { c.list(endpoint,listOf("root")) { true } }
    }
    @Test fun rejectsDifferentOriginOrResourceEvenWithValidXml() {
        for (url in listOf("https://other.example/root/","https://nas.example:8443/other/",
            "https://nas.example:8443/root/?query=1","https://nas.example/root/")) {
            reject { DavFolderClient { req,_ -> response(req).copy(uri=URI(url)) }.list(endpoint,listOf("root")) }
        }
    }
    @Test fun exact207OnlyAndNoAutomaticRetry() {
        for (status in listOf(200,206,301,302,401,403,404,500)) {
            var calls = 0
            reject { DavFolderClient { req,_ -> calls++; response(req).copy(status=status) }.list(endpoint,listOf("root")) }
            assertEquals(1,calls)
        }
    }
    @Test fun onlyExplicitUtf8XmlTypesAccepted() {
        for (type in listOf("text/xml", "Application/XML; charset=\"utf-8\"")) {
            assertEquals(1,DavFolderClient { req,_ -> response(req).copy(contentType=type) }.list(endpoint,listOf("root")).entries.size)
        }
        for (type in listOf(null,"text/html","application/xml; charset=UTF-16","application/xml; charset=UTF-8; charset=UTF-8",
            "application/xml\r\n","application/json","application/xml;foo=bar")) {
            reject { DavFolderClient { req,_ -> response(req).copy(contentType=type) }.list(endpoint,listOf("root")) }
        }
    }
    @Test fun rejectsEmptyOversizedOrMalformedBodies() {
        for (body in listOf(ByteArray(0),ByteArray(1024*1024+1),"<x/>".toByteArray())) {
            reject { DavFolderClient { req,_ -> response(req).copy(body=body) }.list(endpoint,listOf("root")) }
        }
    }
    @Test fun transportCancellationDiscardsResult() {
        var cancelled = false
        try {
            DavFolderClient { req,_ -> cancelled=true; response(req) }.list(endpoint,listOf("root")) { cancelled }
            fail("Expected cancellation")
        } catch (_: InterruptedIOException) {}
    }
    @Test fun callerPathMutationDoesNotChangeRequestScope() {
        val components = mutableListOf("root")
        val report = DavFolderClient { req,_ ->
            components[0] = "different"
            response(req)
        }.list(endpoint,components)
        assertEquals("a",report.entries.single().name)
    }
    @Test fun transportErrorIsRedacted() {
        try {
            DavFolderClient { _,_ -> throw IOException("private URL/token") }.list(endpoint,listOf("root"))
            fail("Expected IOException")
        } catch (e: IOException) {
            assertEquals("WebDAV listing request failed",e.message)
            assertNull(e.cause)
        }
    }
}
