package com.decopa.filerion.core

import java.io.IOException
import java.net.URI

fun main() {
    var checks = 0
    fun verify(ok: Boolean) { check(ok); checks++ }
    fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { checks++; return }
        error("Expected rejection")
    }
    val endpoint = requireNotNull(HttpsEndpoint.parse("https://nas.example:8443"))
    fun row(href: String, directory: Boolean = false, size: String? = "3") =
        "<d:response><d:href>$href</d:href><d:propstat><d:prop><d:resourcetype>" +
        (if (directory) "<d:collection/>" else "") + "</d:resourcetype>" +
        (if (size == null) "" else "<d:getcontentlength>$size</d:getcontentlength>") +
        "</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"
    fun missingSize(href: String, directory: Boolean) = row(href,directory,null).replace("</d:response>",
        "<d:propstat><d:prop><d:getcontentlength/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat></d:response>")
    fun xml(vararg rows: String) = ("<d:multistatus xmlns:d=\"DAV:\">"+rows.joinToString("")+"</d:multistatus>").toByteArray()
    val self = missingSize("/root/",true)
    fun client(body: ByteArray, type: String? = "application/xml; charset=UTF-8", status: Int = 207, uri: URI? = null) =
        DavFolderClient { req,_ -> DavPropfindResponse(uri ?: req.uri,status,type,body) }
    for (i in 0..255) {
        val name = "Türkçe $i"
        val href = requireNotNull(endpoint.resource(listOf("root",name),false)).rawPath
        val result = DavFolderClient { req,_ ->
            verify(req.method == "PROPFIND" && req.depth == "1" && req.acceptEncoding == "identity")
            verify(req.uri.toASCIIString() == "https://nas.example:8443/root/")
            verify(req.body().toString(Charsets.UTF_8).contains("<d:getcontentlength/>"))
            DavPropfindResponse(req.uri,207,"application/xml",xml(self,row(href,size=i.toString())))
        }.list(endpoint,listOf("root"))
        verify(result.complete && result.entries.size == 1)
        verify(result.entries.single().name == name && result.entries.single().bytes == i.toLong())
    }
    val good = xml(self,missingSize("/root/a",false),missingSize("/root/sub/",true))
    val result = client(good).list(endpoint,listOf("root"))
    verify(result.complete && result.entries.size == 2 && result.entries.all { it.bytes == null })
    for (status in listOf(200,206,301,302,401,403,404,500)) reject { client(good,status=status).list(endpoint,listOf("root")) }
    for (type in listOf(null,"text/html","application/xml; charset=UTF-16","application/xml;foo=bar")) reject { client(good,type=type).list(endpoint,listOf("root")) }
    for (url in listOf("https://other.example/root/","https://nas.example:8443/other/","https://nas.example:8443/root/?x=1")) reject { client(good,uri=URI(url)).list(endpoint,listOf("root")) }
    for (href in listOf("/root/%2e%2e","/root/a%2Fb","/root/%FF","/root/%61","/root/sub/a","/other/a")) reject { client(xml(self,row(href))).list(endpoint,listOf("root")) }
    reject { client(xml(self,row("/root/a"),row("/root/A"))).list(endpoint,listOf("root")) }
    reject { client(xml(row("/root/a"))).list(endpoint,listOf("root")) }
    reject { client("<!DOCTYPE x SYSTEM 'file:///nonexistent'>".toByteArray()+good).list(endpoint,listOf("root")) }
    reject { client(ByteArray(1024*1024+1)).list(endpoint,listOf("root")) }
    reject { client(good).list(endpoint,listOf("root")) { true } }
    verify(client(xml(self,*Array(512) { row("/root/f$it") })).list(endpoint,listOf("root")).entries.size == 512)
    reject { client(xml(self,*Array(513) { row("/root/f$it") })).list(endpoint,listOf("root")) }
    println("LOCAL_DAV_ASSERTIONS $checks passed")
}
