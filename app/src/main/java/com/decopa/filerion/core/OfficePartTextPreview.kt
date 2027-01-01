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

/** Passive conventional OOXML parts, not a workbook/presentation renderer.
 * No relationship resolution, formula execution, macros, styles or external I/O. */
internal object OfficePartTextPreview {
    const val MAX_XML_BYTES = 1024 * 1024
    private const val MAX_PARTS = 128
    private const val MAX_CHARS = 32768
    private const val MAX_SHARED = 4096
    private const val MAX_SHARED_CHARS = 131072
    private val sheetNs = setOf("http://schemas.openxmlformats.org/spreadsheetml/2006/main",
        "http://purl.oclc.org/ooxml/spreadsheetml/main")
    private val slideNs = setOf("http://schemas.openxmlformats.org/presentationml/2006/main",
        "http://purl.oclc.org/ooxml/presentationml/main")
    private val drawingNs = setOf("http://schemas.openxmlformats.org/drawingml/2006/main",
        "http://purl.oclc.org/ooxml/drawingml/main")
    private val sheetPattern = Regex("xl/worksheets/sheet([1-9][0-9]{0,3})\\.xml")
    private val slidePattern = Regex("ppt/slides/slide([1-9][0-9]{0,3})\\.xml")
    private val cellPattern = Regex("([A-Z]{1,3})([1-9][0-9]{0,6})")
    data class Part(val index: Int,val count: Int,val name: String,val text: TextPreview)

    fun eligible(entry: DirectoryEntry,listing: DirectoryResult.Entries): Boolean =
        OfficePackagePreview.kind(entry,listing) in setOf(OfficePackagePreview.Kind.XLSX,OfficePackagePreview.Kind.PPTX)

    fun read(kind: OfficePackagePreview.Kind,members: List<ZipMember>,index: Int,cancelled: () -> Boolean,
             load: (String) -> ByteArray): Part {
        OfficePackagePreview.inspect(kind,members,cancelled)
        val pattern = when (kind) {
            OfficePackagePreview.Kind.XLSX -> sheetPattern
            OfficePackagePreview.Kind.PPTX -> slidePattern
            else -> throw IOException("Unsupported Office text kind")
        }
        val parts = members.filterNot { it.directory }.mapNotNull { member ->
            pattern.matchEntire(member.name)?.let { it.groupValues[1].toInt() to member.name }
        }.sortedBy { it.first }
        if (parts.size !in 1..MAX_PARTS || index !in parts.indices)
            throw IOException("Office part selection outside bound")
        val name = parts[index].second
        fun <T> parsePart(path: String,parse: (ByteArray) -> T): T {
            check(cancelled)
            val bytes = load(path)
            try { return parse(bytes) } finally { bytes.fill(0) }
        }
        val text = if (kind == OfficePackagePreview.Kind.XLSX) {
            val shared = if (members.any { !it.directory && it.name == "xl/sharedStrings.xml" })
                parsePart("xl/sharedStrings.xml") { sharedStrings(it,cancelled) } else emptyList()
            parsePart(name) { sheet(it,shared,cancelled) }
        } else parsePart(name) { slide(it,cancelled) }
        check(cancelled)
        return Part(index,parts.size,name,text)
    }

    private fun check(cancelled: () -> Boolean) {
        if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
    }

    private class Output {
        private val text = StringBuilder()
        private var truncated = false
        fun append(value: String) {
            val room = MAX_CHARS-text.length
            if (value.length > room) truncated = true
            if (room > 0) text.append(value,0,minOf(room,value.length))
        }
        fun result(): TextPreview {
            if (text.isNotEmpty() && text.last().isHighSurrogate()) text.setLength(text.length-1)
            return TextPreview(buildString(text.length) {
                for (ch in text) append(if (ch in "\n\r\t") ch else DisplayLabel.safeChar(ch))
            }.trimEnd('\n'),truncated)
        }
    }

    private data class Tag(val uri: String,val name: String)
    private abstract class Handler(private val root: String,private val namespaces: Set<String>,
                                   private val cancelled: () -> Boolean) : DefaultHandler() {
        private val tags = ArrayList<Tag>()
        protected val depth get() = tags.size
        protected var namespace = ""
            private set
        protected fun at(back: Int,ns: String,name: String): Boolean =
            tags.getOrNull(tags.lastIndex-back) == Tag(ns,name)
        private var rootSeen = false
        final override fun startElement(uri: String,localName: String,qName: String,attributes: Attributes) {
            check(cancelled)
            if (depth >= 128) throw SAXException("Office XML depth")
            if (depth == 0) {
                if (rootSeen || localName != root || uri !in namespaces) throw SAXException("Wrong Office XML root")
                namespace = uri
                rootSeen = true
            }
            tags.add(Tag(uri,localName))
            start(uri,localName,attributes)
        }
        final override fun endElement(uri: String,localName: String,qName: String) {
            check(cancelled)
            end(uri,localName)
            tags.removeAt(tags.lastIndex)
        }
        final override fun characters(ch: CharArray,start: Int,length: Int) {
            check(cancelled)
            chars(ch,start,length)
        }
        override fun resolveEntity(publicId: String?,systemId: String?): InputSource =
            throw SAXException("External entity denied")
        protected open fun start(uri: String,name: String,a: Attributes) = Unit
        protected open fun end(uri: String,name: String) = Unit
        protected open fun chars(ch: CharArray,start: Int,length: Int) = Unit
        fun complete() = rootSeen && depth == 0
    }

    private fun parse(bytes: ByteArray,handler: Handler,cancelled: () -> Boolean) {
        check(cancelled)
        if (bytes.size !in 1..MAX_XML_BYTES) throw IOException("Office XML size bound")
        val source = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        if (source.contains("<!") || source.contains('\u0000')) throw IOException("Unsupported XML declaration")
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
        } catch (e: SAXException) { throw IOException("Invalid Office XML",e) }
        catch (e: javax.xml.parsers.ParserConfigurationException) { throw IOException("Office parser unavailable",e) }
        check(cancelled)
        if (!handler.complete()) throw IOException("Incomplete Office XML")
    }

    internal fun sharedStrings(bytes: ByteArray,cancelled: () -> Boolean = { false }): List<String> {
        val values = ArrayList<String>()
        val value = StringBuilder()
        var total = 0
        var item = false
        var capture = -1
        val handler = object : Handler("sst",sheetNs,cancelled) {
            override fun start(uri: String,name: String,a: Attributes) {
                if (capture >= 0) throw SAXException("Nested shared text")
                if (depth == 2 && uri == namespace && name == "si") {
                    if (values.size >= MAX_SHARED) throw SAXException("Shared string count bound")
                    item = true
                    value.setLength(0)
                }
                if (item && uri == namespace && name == "t" &&
                    ((depth == 3 && at(1,namespace,"si")) ||
                     (depth == 4 && at(1,namespace,"r") && at(2,namespace,"si")))) capture = depth
            }
            override fun chars(ch: CharArray,start: Int,length: Int) {
                if (capture == depth) {
                    if (length > MAX_SHARED_CHARS-total) throw SAXException("Shared text bound")
                    total += length
                    value.append(ch,start,length)
                }
            }
            override fun end(uri: String,name: String) {
                if (capture == depth) capture = -1
                if (item && depth == 2 && uri == namespace && name == "si") {
                    values.add(value.toString())
                    item = false
                }
            }
        }
        parse(bytes,handler,cancelled)
        return values.toList()
    }

    internal fun sheet(bytes: ByteArray,shared: List<String>,cancelled: () -> Boolean = { false }): TextPreview {
        val output = Output()
        val cell = StringBuilder()
        var capture = -1
        var sheetData = false
        var seenData = false
        var inCell = false
        var address = ""
        var type = ""
        var formula = false
        var seenValue = false
        var cells = 0
        val seen = HashSet<String>()
        val handler = object : Handler("worksheet",sheetNs,cancelled) {
            override fun start(uri: String,name: String,a: Attributes) {
                if (capture >= 0) throw SAXException("Nested cell text")
                if (uri != namespace) return
                if (depth == 2 && name == "sheetData") {
                    if (seenData) throw SAXException("Duplicate sheet data")
                    seenData = true
                    sheetData = true
                }
                if (!sheetData) return
                if (depth == 4 && name == "c" && at(1,namespace,"row") && at(2,namespace,"sheetData")) {
                    if (++cells > 8192) throw SAXException("Cell count bound")
                    address = a.getValue("r") ?: throw SAXException("Missing cell address")
                    val ref = cellPattern.matchEntire(address) ?: throw SAXException("Invalid cell address")
                    val column = ref.groupValues[1].fold(0) { acc,ch -> acc*26+(ch-'A')+1 }
                    if (column > 16384 || ref.groupValues[2].toInt() > 1048576 || !seen.add(address))
                        throw SAXException("Invalid or duplicate cell address")
                    type = a.getValue("t") ?: "n"
                    if (type !in setOf("n","s","inlineStr","str","b","e","d")) throw SAXException("Unsupported cell type")
                    inCell = true
                    formula = false
                    seenValue = false
                    cell.setLength(0)
                }
                if (!inCell) return
                if (depth == 5 && name == "f") formula = true
                if (depth == 5 && name == "v") {
                    if (seenValue || type == "inlineStr") throw SAXException("Ambiguous cell value")
                    seenValue = true
                    capture = depth
                }
                if (type == "inlineStr" && name == "t" &&
                    ((depth == 6 && at(1,namespace,"is")) ||
                     (depth == 7 && at(1,namespace,"r") && at(2,namespace,"is")))) capture = depth
            }
            override fun chars(ch: CharArray,start: Int,length: Int) {
                if (capture == depth) {
                    if (length > MAX_CHARS-cell.length) throw SAXException("Cell text bound")
                    cell.append(ch,start,length)
                }
            }
            override fun end(uri: String,name: String) {
                if (capture == depth) capture = -1
                if (inCell && depth == 4 && uri == namespace && name == "c") {
                    val raw = cell.toString()
                    val value = if (type == "s" && seenValue) {
                        val i = raw.toIntOrNull() ?: throw SAXException("Invalid shared string index")
                        shared.getOrNull(i) ?: throw SAXException("Missing shared string")
                    } else raw
                    if (value.isNotEmpty() || formula || seenValue) {
                        output.append(address)
                        if (formula) output.append(" [f]")
                        output.append(": ")
                        output.append(value)
                        output.append("\n")
                    }
                    inCell = false
                }
                if (depth == 2 && uri == namespace && name == "sheetData") sheetData = false
            }
        }
        parse(bytes,handler,cancelled)
        if (!seenData) throw IOException("Missing sheet data")
        return output.result()
    }

    internal fun slide(bytes: ByteArray,cancelled: () -> Boolean = { false }): TextPreview {
        val output = Output()
        var capture = -1
        val handler = object : Handler("sld",slideNs,cancelled) {
            override fun start(uri: String,name: String,a: Attributes) {
                if (capture >= 0) throw SAXException("Nested slide text")
                if (uri in drawingNs && name == "t" && at(1,uri,"r")) capture = depth
            }
            override fun chars(ch: CharArray,start: Int,length: Int) {
                if (capture == depth) output.append(String(ch,start,length))
            }
            override fun end(uri: String,name: String) {
                if (capture == depth) capture = -1
                if (uri in drawingNs && name == "p") output.append("\n")
            }
        }
        parse(bytes,handler,cancelled)
        return output.result()
    }
}
