package com.decopa.filerion.core

import java.io.IOException
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

/** Bounded EPUB spine text, not an HTML renderer or a full EPUB validator. */
internal object EpubTextPreview {
    const val MAX_XML = 1024 * 1024
    const val MAX_CHARS = 32768
    const val MAX_CHAPTERS = 128
    private const val CONTAINER = "urn:oasis:names:tc:opendocument:xmlns:container"
    private const val OPF = "http://www.idpf.org/2007/opf"
    private const val XHTML = "http://www.w3.org/1999/xhtml"
    private const val MIME = "application/epub+zip"
    data class Chapter(val index: Int,val count: Int,val text: TextPreview)
    private data class Item(val href: String,val type: String)

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        entry.mimeType == MIME && entry.displayName.endsWith(".epub",ignoreCase=true) &&
            FileChecksum.eligible(entry,listing) &&
            (entry.sizeBytes == null || entry.sizeBytes in 22L..ZipMetadataIndex.MAX_ARCHIVE)

    private fun check(cancelled: () -> Boolean) {
        if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
    }

    // Restrict references to literal portable ZIP names. No URL decoding,
    // parent traversal, query, fragment, absolute URI or filesystem resolution.
    private fun local(base: String, name: String): String {
        if (name.length !in 1..1024 || name.any { it in ":?#%\\ " || it.isISOControl() })
            throw IOException("Unsupported EPUB path")
        if (name.split('/').any { DestinationNamePolicy.rejection(it) != null })
            throw IOException("Unsupported EPUB path")
        return base + name
    }

    private fun parse(bytes: ByteArray, cancelled: () -> Boolean, handler: DefaultHandler,
                      allowHtmlDoctype: Boolean = false) {
        try {
            check(cancelled)
            if (bytes.size !in 1..MAX_XML) throw IOException("EPUB XML bound")
            var source = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
                .removePrefix("\uFEFF")
            if (allowHtmlDoctype) source = source.replaceFirst("<!DOCTYPE html>","")
            if (source.contains("<!") || source.contains('\u0000')) throw IOException("Unsupported EPUB declaration")
            val factory = SAXParserFactory.newInstance().apply {
                isNamespaceAware = true
                isValidating = false
                setFeature("http://xml.org/sax/features/external-general-entities",false)
                setFeature("http://xml.org/sax/features/external-parameter-entities",false)
            }
            val reader = factory.newSAXParser().xmlReader
            var depth = 0
            reader.contentHandler = object : DefaultHandler() {
                override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
                    check(cancelled)
                    if (++depth > 128 || attributes.getValue("http://www.w3.org/XML/1998/namespace","base") != null)
                        throw SAXException("Unsupported EPUB XML structure")
                    handler.startElement(uri,localName,qName,attributes)
                }
                override fun characters(ch: CharArray,start: Int,length: Int) {
                    check(cancelled)
                    handler.characters(ch,start,length)
                }
                override fun endElement(uri: String,localName: String,qName: String) {
                    check(cancelled)
                    handler.endElement(uri,localName,qName)
                    depth--
                }
            }
            reader.entityResolver = org.xml.sax.EntityResolver { _,_ -> throw SAXException("External entity denied") }
            reader.errorHandler = DefaultHandler()
            reader.parse(InputSource(StringReader(source)))
            check(cancelled)
        } catch (e: SAXException) { throw IOException("Invalid EPUB XML",e) }
        catch (e: javax.xml.parsers.ParserConfigurationException) { throw IOException("EPUB parser unavailable",e) }
        finally { bytes.fill(0) }
    }

    fun read(members: List<ZipMember>, index: Int, cancelled: () -> Boolean,
             part: (String,Int) -> ByteArray): Chapter {
        check(cancelled)
        if (index !in 0 until MAX_CHAPTERS || members.size > ZipMetadataIndex.MAX_ENTRIES ||
            members.any { it.name == "META-INF/encryption.xml" }) throw IOException("Unsupported EPUB")
        val mime = members.singleOrNull { it.name == "mimetype" && !it.directory && it.method == 0 }
            ?: throw IOException("Missing stored EPUB MIME")
        val type = part(mime.name,64)
        try { if (!type.contentEquals(MIME.toByteArray())) throw IOException("Invalid EPUB MIME") }
        finally { type.fill(0) }

        var depth = 0
        var rootfiles = false
        var packagePath: String? = null
        parse(part("META-INF/container.xml",MAX_XML),cancelled,object : DefaultHandler() {
            override fun startElement(uri: String,localName: String,qName: String,a: Attributes) {
                depth++
                if (depth == 1 && (uri != CONTAINER || localName != "container")) throw SAXException("Invalid container")
                if (depth == 2 && uri == CONTAINER && localName == "rootfiles") rootfiles = true
                if (depth == 3 && rootfiles && uri == CONTAINER && localName == "rootfile") {
                    if (packagePath != null || a.getValue("media-type") != "application/oebps-package+xml")
                        throw SAXException("Unsupported rootfile")
                    packagePath = local("",a.getValue("full-path") ?: throw SAXException("Missing rootfile path"))
                }
            }
            override fun endElement(uri: String,localName: String,qName: String) {
                if (depth == 2) rootfiles = false
                depth--
            }
        })
        val opf = packagePath ?: throw IOException("Missing EPUB package")
        val base = opf.substringBeforeLast('/',"").let { if (it.isEmpty()) "" else "$it/" }
        val items = LinkedHashMap<String,Item>()
        val spine = ArrayList<String>()
        depth = 0
        var section = ""
        var seenManifest = false
        var seenSpine = false
        parse(part(opf,MAX_XML),cancelled,object : DefaultHandler() {
            override fun startElement(uri: String,localName: String,qName: String,a: Attributes) {
                depth++
                if (depth == 1 && (uri != OPF || localName != "package")) throw SAXException("Invalid package")
                if (depth == 2 && uri == OPF) {
                    section = localName
                    if (section == "manifest") {
                        if (seenManifest) throw SAXException("Duplicate manifest")
                        seenManifest = true
                    }
                    if (section == "spine") {
                        if (seenSpine) throw SAXException("Duplicate spine")
                        seenSpine = true
                    }
                }
                if (depth != 3 || uri != OPF) return
                if (section == "manifest" && localName == "item") {
                    val id = a.getValue("id") ?: throw SAXException("Missing item id")
                    val href = a.getValue("href") ?: throw SAXException("Missing item href")
                    val type = a.getValue("media-type") ?: throw SAXException("Missing item type")
                    if (id.length !in 1..256 || items.size >= 512 || items.put(id,Item(href,type)) != null)
                        throw SAXException("Invalid manifest item")
                }
                if (section == "spine" && localName == "itemref" && a.getValue("linear") != "no") {
                    if (spine.size >= MAX_CHAPTERS) throw SAXException("EPUB spine bound")
                    spine.add(a.getValue("idref") ?: throw SAXException("Missing itemref"))
                }
            }
            override fun endElement(uri: String,localName: String,qName: String) {
                if (depth == 2) section = ""
                depth--
            }
        })
        if (!seenManifest || !seenSpine || index !in spine.indices) throw IOException("Missing EPUB chapter")
        val chapters = spine.map { id ->
            val item = items[id] ?: throw IOException("Unknown spine item")
            if (item.type != "application/xhtml+xml") throw IOException("Unsupported spine item")
            val name = local(base,item.href)
            if (members.none { it.name == name && !it.directory && it.bytes in 1L..MAX_XML.toLong() })
                throw IOException("Missing or oversized chapter")
            name
        }
        val output = StringBuilder()
        var truncated = false
        fun append(value: CharSequence) {
            val room = MAX_CHARS-output.length
            if (value.length > room) truncated = true
            if (room > 0) output.append(value,0,minOf(room,value.length))
        }
        depth = 0
        var inBody = false
        var seenBody = false
        var skipDepth = -1
        val blocks = setOf("p","div","section","article","h1","h2","h3","h4","h5","h6","li","blockquote","pre","tr")
        parse(part(chapters[index],MAX_XML),cancelled,object : DefaultHandler() {
            override fun startElement(uri: String,localName: String,qName: String,a: Attributes) {
                depth++
                if (depth == 1 && (uri != XHTML || localName != "html")) throw SAXException("Invalid chapter root")
                if (depth == 2 && uri == XHTML && localName == "body") {
                    if (seenBody) throw SAXException("Duplicate chapter body")
                    seenBody = true
                    inBody = true
                }
                if (!inBody || skipDepth >= 0) return
                if (uri != XHTML || localName in setOf("script","style","iframe","object","embed","template","noscript")) {
                    skipDepth = depth
                    return
                }
                if (localName == "br") append("\n")
            }
            override fun characters(ch: CharArray,start: Int,length: Int) {
                if (!inBody || skipDepth >= 0 || length == 0) return
                val room = MAX_CHARS-output.length
                if (length > room) truncated = true
                if (room > 0) output.append(ch,start,minOf(length,room))
            }
            override fun endElement(uri: String,localName: String,qName: String) {
                if (skipDepth == depth) skipDepth = -1
                else if (inBody && skipDepth < 0 && uri == XHTML && localName in blocks) append("\n")
                if (depth == 2 && uri == XHTML && localName == "body") inBody = false
                depth--
            }
        },allowHtmlDoctype=true)
        if (!seenBody) throw IOException("Missing chapter body")
        if (output.isNotEmpty() && output.last().isHighSurrogate()) output.setLength(output.length-1)
        val safe = buildString(output.length) {
            for (ch in output) append(if (ch == '\n' || ch == '\r' || ch == '\t') ch else DisplayLabel.safeChar(ch))
        }
        return Chapter(index,chapters.size,TextPreview(safe.trim(),truncated))
    }
}
