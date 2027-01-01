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

/** Passive extraction of main-document text only. No relationships, external
 * entities, styles, macros, embedded objects or rendering are processed. */
internal object DocxTextPreview {
    const val MAX_XML_BYTES = 1024 * 1024
    const val MAX_CHARS = 32768
    private const val MAX_DEPTH = 128
    private val namespaces = setOf("http://schemas.openxmlformats.org/wordprocessingml/2006/main",
        "http://purl.oclc.org/ooxml/wordprocessingml/main")

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        OfficePackagePreview.kind(entry,listing) == OfficePackagePreview.Kind.DOCX

    fun parse(bytes: ByteArray, cancelled: () -> Boolean = { false }): TextPreview {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        check()
        if (bytes.size !in 1..MAX_XML_BYTES) throw IOException("DOCX XML size bound")
        val source = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
            .removePrefix("\uFEFF")
        // Reject all markup declarations before parsing, including DTD/entity
        // declarations, comments and CDATA. Only strict UTF-8 text is admitted.
        // A character reader prevents an XML declaration from switching encoding.
        if (source.contains("<!") || source.contains('\u0000')) throw IOException("Unsupported XML declaration")
        val output = StringBuilder()
        var truncated = false
        fun append(value: CharSequence) {
            val room = MAX_CHARS-output.length
            if (value.length > room) truncated = true
            if (room > 0) output.append(value,0,minOf(room,value.length))
        }
        var depth = 0
        var rootNamespace = ""
        var body = false
        var seenBody = false
        var textDepth = -1
        val handler = object : DefaultHandler() {
            override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
                check()
                depth++
                if (depth > MAX_DEPTH) throw SAXException("DOCX XML nesting bound")
                if (depth == 1) {
                    if (localName != "document" || uri !in namespaces) throw SAXException("Invalid DOCX root")
                    rootNamespace = uri
                }
                if (textDepth >= 0) throw SAXException("Nested document text")
                if (depth == 2 && uri == rootNamespace && localName == "body") {
                    if (seenBody) throw SAXException("Duplicate body")
                    seenBody = true
                    body = true
                }
                if (!body || uri != rootNamespace) return
                when (localName) {
                    "t" -> textDepth = depth
                    "tab" -> append("\t")
                    "br", "cr" -> append("\n")
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                check()
                if (textDepth >= 0 && depth == textDepth && length > 0) {
                    val room = MAX_CHARS-output.length
                    if (length > room) truncated = true
                    if (room > 0) output.append(ch,start,minOf(length,room))
                }
            }

            override fun endElement(uri: String, localName: String, qName: String) {
                check()
                if (textDepth == depth) textDepth = -1
                if (body && uri == rootNamespace && localName == "p") append("\n")
                if (depth == 2 && uri == rootNamespace && localName == "body") body = false
                depth--
            }

            override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
                throw SAXException("External XML entity denied")
        }
        try {
            val factory = SAXParserFactory.newInstance().apply {
                isNamespaceAware = true
                isValidating = false
                setFeature("http://xml.org/sax/features/external-general-entities",false)
                setFeature("http://xml.org/sax/features/external-parameter-entities",false)
            }
            val reader = factory.newSAXParser().xmlReader
            reader.contentHandler = handler
            reader.entityResolver = handler
            reader.errorHandler = handler
            reader.parse(InputSource(StringReader(source)))
        } catch (e: SAXException) {
            throw IOException("Invalid DOCX XML",e)
        } catch (e: javax.xml.parsers.ParserConfigurationException) {
            throw IOException("DOCX parser unavailable",e)
        }
        check()
        if (!seenBody || depth != 0) throw IOException("Missing DOCX body")
        if (output.isNotEmpty() && output.last().isHighSurrogate()) output.setLength(output.length-1)
        val text = buildString(output.length) {
            for (ch in output) append(if (ch == '\n' || ch == '\r' || ch == '\t') ch else DisplayLabel.safeChar(ch))
        }
        return TextPreview(text.trimEnd('\n'),truncated)
    }
}
