package com.decopa.filerion.core

import java.io.IOException
import java.io.StringReader
import java.net.URI
import java.net.URISyntaxException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

/** Conservative ASCII opaque-tag subset, no header injection, lists, weak
 * validators or wildcard accepted as strong version evidence. */
internal object DavEntityTag {
    fun strong(value: String?): Boolean = value != null && value.length in 2..258 &&
        value.first() == '"' && value.last() == '"' &&
        value.substring(1,value.lastIndex).all { it.code in 33..126 && it != '"' && it.code != 92 }
    fun valid(value: String): Boolean = strong(value) ||
        (value.startsWith("W/") && strong(value.substring(2)))
}

internal data class DavEntry(val name: String, val collection: Boolean,
                             val bytes: Long?, val resource: URI, val strongTag: String? = null) {
    override fun toString(): String = "DavEntry(redacted)"
}
internal data class DavListing(val entries: List<DavEntry>, val failed: Int) {
    val complete: Boolean get() = failed == 0
}

/** Conservative, offline Depth:1 multistatus parser. No transport or write authority.
 * Reject all XML declarations of markup (including DTD, comments, CDATA), noncanonical
 * hrefs, extensions to resource type, and ambiguous identities. No entity resolution.
 */
internal object WebDavListing {
    private const val DAV = "DAV:"
    private const val MAX_XML = 1024 * 1024
    private const val MAX_NODES = 8192
    private const val MAX_DEPTH = 12
    private const val MAX_TEXT = 8192
    private fun reject(): Nothing = throw IOException("Invalid or unsupported WebDAV listing")
    private class Node(val ns: String, val name: String) {
        val children = ArrayList<Node>()
        val text = StringBuilder()
        fun all(local: String) = children.filter { it.ns == DAV && it.name == local }
        fun one(local: String): Node? {
            val found = all(local)
            if (found.size > 1) reject()
            return found.singleOrNull()
        }
        fun required(local: String) = one(local) ?: reject()
        fun scalar(): String {
            if (children.isNotEmpty()) reject()
            val value = text.toString()
            if (value != value.trim()) reject()
            return value
        }
        fun only(vararg allowed: String) {
            if (children.any { it.ns != DAV || it.name !in allowed }) reject()
        }
        fun container() {
            if (text.any { !it.isWhitespace() }) reject()
        }
    }

    private fun parseXml(body: ByteArray, check: () -> Unit): Node {
        if (body.isEmpty() || body.size > MAX_XML) reject()
        val xml = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(body)).toString()
            .removePrefix("\uFEFF")
        // Strict UTF-8 text, no declarations capable of defining entities or external resources.
        // This intentionally excludes comments and CDATA as well.
        if ("<!" in xml) reject()
        val declaration = Regex("""^<\?xml\s+[^?]*\?>""").find(xml)?.value
        if (declaration != null) {
            val encoding = Regex("""\bencoding\s*=\s*(['"])([^'"]+)\1""").find(declaration)
            if (encoding != null && !encoding.groupValues[2].equals("UTF-8", true)) reject()
        }
        val stack = ArrayList<Node>()
        var root: Node? = null
        var count = 0
        val handler = object : DefaultHandler() {
            override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
                check()
                if (++count > MAX_NODES || stack.size >= MAX_DEPTH || attributes.length != 0) reject()
                val node = Node(uri, localName)
                if (stack.isEmpty()) {
                    if (root != null) reject()
                    root = node
                } else stack.last().children.add(node)
                stack.add(node)
            }
            override fun endElement(uri: String, localName: String, qName: String) {
                check()
                if (stack.isEmpty()) reject()
                stack.removeAt(stack.lastIndex)
            }
            override fun characters(ch: CharArray, start: Int, length: Int) {
                check()
                val node = stack.lastOrNull() ?: return
                if (length > MAX_TEXT - node.text.length) reject()
                node.text.append(ch,start,length)
            }
            override fun processingInstruction(target: String, data: String) { reject() }
            override fun skippedEntity(name: String) { reject() }
            override fun error(e: org.xml.sax.SAXParseException) { throw e }
            override fun fatalError(e: org.xml.sax.SAXParseException) { throw e }
            override fun resolveEntity(publicId: String?, systemId: String?): InputSource {
                throw SAXException("External entities prohibited")
            }
        }
        val parser = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser()
        val reader = parser.xmlReader
        reader.contentHandler = handler
        reader.entityResolver = handler
        reader.errorHandler = handler
        reader.parse(InputSource(StringReader(xml)))
        return root ?: reject()
    }

    private data class Identity(val components: List<String>, val collection: Boolean, val uri: URI)
    private fun identity(endpoint: HttpsEndpoint, href: String): Identity {
        if (href.length !in 1..8192 || href.any { it.code !in 33..126 }) reject()
        val uri = try { URI(href) } catch (_: URISyntaxException) { reject() }
        if (uri.isOpaque || uri.rawQuery != null || uri.rawFragment != null || uri.rawUserInfo != null) reject()
        if (uri.isAbsolute) {
            val authority = uri.rawAuthority ?: reject()
            val origin = HttpsEndpoint.parse("${uri.scheme}://$authority") ?: reject()
            if (!endpoint.sameOrigin(origin)) reject()
        } else if (uri.rawAuthority != null || !href.startsWith('/') || href.startsWith("//")) reject()
        val raw = uri.rawPath ?: reject()
        if (!raw.startsWith('/') || "//" in raw) reject()
        val decoded = uri.path ?: reject()
        val collection = raw.endsWith('/')
        val inner = decoded.removePrefix("/").removeSuffix("/")
        val parts = if (inner.isEmpty()) emptyList() else inner.split('/')
        val canonical = endpoint.resource(parts,collection) ?: reject()
        // URI equality compares percent-escape hex case without accepting extra encodings.
        // Compare only paths: a different origin is already rejected above.
        if (URI(canonical.rawPath) != URI(raw)) reject()
        return Identity(parts,collection,canonical)
    }

    private fun status(node: Node): Int {
        val match = Regex("""HTTP/1\.[01] ([1-5][0-9]{2})(?: [^\r\n]*)?""").matchEntire(node.scalar()) ?: reject()
        return match.groupValues[1].toInt()
    }

    fun parse(endpoint: HttpsEndpoint, folder: List<String>, body: ByteArray,
              cancelled: () -> Boolean = { false }): DavListing {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException("WebDAV cancelled")
        }
        check()
        if (endpoint.resource(folder,true) == null) reject()
        try {
            val root = parseXml(body,::check)
            if (root.ns != DAV || root.name != "multistatus") reject()
            root.container()
            val responses = root.all("response")
            if (responses.size !in 1..513 || responses.size != root.children.size) reject()
            var self = false
            var failed = 0
            val seen = HashSet<String>()
            val names = HashSet<String>()
            val entries = ArrayList<DavEntry>()
            for (response in responses) {
                check()
                response.container()
                response.only("href", "status", "propstat")
                val id = identity(endpoint,response.required("href").scalar())
                val isSelf = id.components == folder
                if (isSelf) {
                    if (self || !id.collection) reject()
                    self = true
                } else {
                    if (id.components.size != folder.size+1 || id.components.dropLast(1) != folder) reject()
                    if (!names.add(DestinationNamePolicy.key(id.components.last()))) reject()
                }
                if (!seen.add(id.uri.toASCIIString())) reject()
                val direct = response.one("status")
                val props = response.all("propstat")
                if (direct != null) {
                    if (props.isNotEmpty() || status(direct) !in 400..599 || isSelf) reject()
                    failed++
                    continue
                }
                if (props.isEmpty()) reject()
                var unavailable = false
                var resourceType: Node? = null
                var length: Node? = null
                var tag: Node? = null
                var typeSeen = false
                var lengthSeen = false
                var tagSeen = false
                for (propstat in props) {
                    propstat.container()
                    propstat.only("status", "prop")
                    val code = status(propstat.required("status"))
                    val prop = propstat.required("prop")
                    prop.container()
                    if (code != 200 && code !in 400..599) reject()
                    prop.only("resourcetype", "getcontentlength", "getetag")
                    if (prop.children.isEmpty()) reject()
                    prop.one("resourcetype")?.let {
                        if (typeSeen) reject()
                        typeSeen = true
                        if (code == 200) resourceType = it else unavailable = true
                    }
                    prop.one("getcontentlength")?.let {
                        if (lengthSeen) reject()
                        lengthSeen = true
                        if (code == 200) length = it
                        else if (code != 404) unavailable = true
                    }
                    prop.one("getetag")?.let {
                        if (tagSeen) reject()
                        tagSeen = true
                        if (code == 200) tag = it
                        else if (code != 404) unavailable = true
                    }
                }
                if (unavailable) {
                    if (isSelf) reject()
                    failed++
                    continue
                }
                val type = resourceType ?: reject()
                type.container()
                val directory = type.children.isNotEmpty()
                if (directory) {
                    if (type.children.size != 1 || type.children.single().ns != DAV ||
                        type.children.single().name != "collection") reject()
                    val collectionNode = type.children.single()
                    if (collectionNode.children.isNotEmpty()) reject()
                    collectionNode.container()
                }
                if (directory != id.collection) reject()
                val bytes = length?.scalar()?.let {
                    if (it.length !in 1..19 || it.any { ch -> ch !in '0'..'9' }) reject()
                    it.toLongOrNull() ?: reject()
                }
                val validator = tag?.scalar()?.let {
                    if (!DavEntityTag.valid(it)) reject()
                    it.takeIf(DavEntityTag::strong)
                }
                if (!isSelf) entries.add(DavEntry(id.components.last(),directory,if (directory) null else bytes,id.uri,
                    if (directory) null else validator))
            }
            if (!self || entries.size+failed > 512) reject()
            check()
            return DavListing(entries.toList(),failed)
        } catch (e: java.io.InterruptedIOException) {
            throw e
        } catch (_: Exception) {
            check()
            reject()
        }
    }
}
