package com.decopa.filerion.core

import java.io.IOException
import java.io.InterruptedIOException
import org.junit.Assert.*
import org.junit.Test

class WebDavListingTest {
    private val endpoint = requireNotNull(HttpsEndpoint.parse("https://nas.example"))
    private fun xml(vararg rows: String) = ("<d:multistatus xmlns:d=\"DAV:\">"+rows.joinToString("")+"</d:multistatus>").toByteArray()
    private fun row(href: String, directory: Boolean = false, length: String? = "3", status: Int = 200): String =
        "<d:response><d:href>$href</d:href><d:propstat><d:prop><d:resourcetype>"+
        (if (directory) "<d:collection/>" else "")+"</d:resourcetype>"+
        (if (length == null) "" else "<d:getcontentlength>$length</d:getcontentlength>")+
        "</d:prop><d:status>HTTP/1.1 $status Test</d:status></d:propstat></d:response>"
    private val self = row("/root/",true,null)
    private fun parse(vararg rows: String) = WebDavListing.parse(endpoint,listOf("root"),xml(self,*rows))
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }
    @Test fun selfAndDirectChildrenWithEncodedNames() {
        val result = parse(row("/root/T%C3%BCrk%C3%A7e%20dosya"),row("https://NAS.example:443/root/sub/",true,null))
        assertTrue(result.complete)
        assertEquals(listOf("Türkçe dosya","sub"),result.entries.map { it.name })
        assertEquals(3L,result.entries[0].bytes)
        assertNull(result.entries[1].bytes)
        assertTrue(result.entries[1].collection)
    }
    @Test fun rootAndEmptyFolder() {
        assertTrue(parse().entries.isEmpty())
        assertEquals("file",WebDavListing.parse(endpoint,emptyList(),xml(row("/",true,null),row("/file"))).entries.single().name)
    }
    @Test fun missingSelfOrInvalidSelfRejected() {
        for (body in listOf(xml(row("/root/a")),xml(self,self),xml(row("/root",false)),xml(row("/root/",true,null,403)))) {
            reject { WebDavListing.parse(endpoint,listOf("root"),body) }
        }
    }
    @Test fun outsideOriginAndFolderRejected() {
        for (href in listOf("https://other.example/root/a","http://nas.example/root/a","https://nas.example:8443/root/a",
            "//nas.example/root/a","/other/a","/root/sub/a","/ROOT/a","/root/a?x=1","/root/a#x","https://u@nas.example/root/a")) {
            reject { parse(row(href)) }
        }
    }
    @Test fun encodedTraversalAndInvalidUtf8Rejected() {
        for (href in listOf("/root/%2e%2e","/root/a%2Fb","/root/a%5Cb","/root/%252e","/root/%FF",
            "/root/%61","/root//a","/root/../a","/root/%EF%BC%85")) reject { parse(row(href)) }
    }
    @Test fun duplicateAndCompatibilityNameCollisionRejected() {
        reject { parse(row("/root/a"),row("/root/a")) }
        reject { parse(row("/root/a"),row("/root/A")) }
        reject { parse(row("/root/a"),row("/root/%EF%BD%81")) }
        reject { parse(row("/root/a"),row("/root/a/",true,null)) }
    }
    @Test fun failureRowsAreNotAdmittedAsSuccessful() {
        val direct = "<d:response><d:href>/root/denied</d:href><d:status>HTTP/1.1 403 Forbidden</d:status></d:response>"
        val result = parse(row("/root/good"),row("/root/missing",status=404),direct)
        assertFalse(result.complete)
        assertEquals(2,result.failed)
        assertEquals("good",result.entries.single().name)
    }
    @Test fun invalidResourceTypeOrLengthRejected() {
        reject { parse(row("/root/a/")) }
        reject { parse(row("/root/a",true)) }
        for (size in listOf("-1","+3","3.0","9223372036854775808","")) reject { parse(row("/root/a",length=size)) }
        assertNull(parse(row("/root/a",length=null)).entries.single().bytes)
    }
    @Test fun externalEntitiesAndDeclarationsRejectedWithoutResolution() {
        for (prefix in listOf("<!DOCTYPE d:multistatus [<!ENTITY x SYSTEM 'file:///nonexistent'>]>",
            "<!DOCTYPE d:multistatus SYSTEM 'https://invalid.invalid/dtd'>","<!-- comment -->","<?other value?>",
            "<?xml version=\"1.0\" encoding=\"UTF-16\"?>")) {
            reject { WebDavListing.parse(endpoint,listOf("root"),prefix.toByteArray()+xml(self)) }
        }
    }
    @Test fun namespaceAndDuplicatePropertiesStrict() {
        reject { WebDavListing.parse(endpoint,listOf("root"),"<multistatus/>".toByteArray()) }
        val bad = row("/root/a").replace("</d:prop>","<d:getcontentlength>4</d:getcontentlength></d:prop>")
        reject { parse(bad) }
        val unknown = row("/root/a").replace("<d:resourcetype></d:resourcetype>","<d:resourcetype><d:unknown/></d:resourcetype>")
        reject { parse(unknown) }
    }
    @Test fun boundsAndCancellation() {
        reject { WebDavListing.parse(endpoint,listOf("root"),ByteArray(1024*1024+1)) }
        reject { parse(*Array(513) { row("/root/f$it") }) }
        assertEquals(512,parse(*Array(512) { row("/root/f$it") }).entries.size)
        try {
            WebDavListing.parse(endpoint,listOf("root"),xml(self)) { true }
            fail("Expected cancellation")
        } catch (_: InterruptedIOException) { }
    }
    @Test fun alternateBaseAndAmbiguousResponseShapeRejected() {
        reject { parse(row("/root/a").replace("<d:response>","<d:response xml:base=\"https://other.example/\">")) }
        reject { parse(row("/root/a").replace("</d:response>","<d:location><d:href>/other</d:href></d:location></d:response>")) }
        reject { parse(row("/root/a").replace("</d:propstat>","<d:status>HTTP/1.1 404 Test</d:status></d:propstat>")) }
        reject { parse(row(" /root/a")) }
    }
    @Test fun excessiveDepthAndTextAndMalformedXmlRejected() {
        val deep = "<d:unknown>".repeat(13)+"</d:unknown>".repeat(13)
        reject { parse(row("/root/a").replace("</d:prop>",deep+"</d:prop>")) }
        reject { parse(row("/root/"+"x".repeat(8193))) }
        reject { WebDavListing.parse(endpoint,listOf("root"),xml(self).copyOf(xml(self).size-3)) }
    }
    @Test fun missingOptionalLengthDoesNotInvalidateCollectionOrFile() {
        fun missingSize(href: String, folder: Boolean) = row(href,folder,null).replace("</d:response>",
            "<d:propstat><d:prop><d:getcontentlength/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat></d:response>")
        val report = WebDavListing.parse(endpoint,listOf("root"),xml(missingSize("/root/",true),
            missingSize("/root/sub/",true),missingSize("/root/a",false)))
        assertTrue(report.complete)
        assertEquals(2,report.entries.size)
        assertTrue(report.entries.all { it.bytes == null })
    }
    @Test fun duplicatePropertyAcrossSuccessAndFailureRejected() {
        val bad = row("/root/a").replace("</d:response>",
            "<d:propstat><d:prop><d:getcontentlength/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat></d:response>")
        reject { parse(bad) }
    }
    @Test fun xmlEscapeAndNumericReferenceAreDataNotMarkup() {
        val p = parse(row("/root/a&amp;b"),row("/root/%23x"))
        assertEquals(listOf("a&b","#x"),p.entries.map { it.name })
    }
    @Test fun onlyStrongVersionEvidenceIsRetainedAndAmbiguityRejects() {
        fun tagged(value: String) = row("/root/a").replace("</d:prop>","<d:getetag>$value</d:getetag></d:prop>")
        assertEquals("\"v1\"",parse(tagged("&quot;v1&quot;")).entries.single().strongTag)
        assertNull(parse(tagged("W/&quot;v1&quot;")).entries.single().strongTag)
        assertNull(parse(row("/root/a")).entries.single().strongTag)
        for (value in listOf("*","v1","&quot;a&quot;, &quot;b&quot;","&quot;a&#10;b&quot;","&quot;"+"x".repeat(257)+"&quot;")) {
            reject { parse(tagged(value)) }
        }
        reject { parse(tagged("&quot;v1&quot;").replace("</d:prop>","<d:getetag>&quot;v2&quot;</d:getetag></d:prop>")) }
    }

}
