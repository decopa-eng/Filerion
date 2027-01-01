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

/** Passive conventional OOXML parts in declared document order.
 * Resolve only supported internal relationships; no formula execution, macros, styles or external I/O. */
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
    private val chartPattern = Regex("xl/chartsheets/sheet([1-9][0-9]{0,3})\\.xml")
    private val cellPattern = Regex("([A-Z]{1,3})([1-9][0-9]{0,6})")
    private val officeRelNs = setOf("http://schemas.openxmlformats.org/officeDocument/2006/relationships",
        "http://purl.oclc.org/ooxml/officeDocument/relationships")
    private val packageRelNs = setOf("http://schemas.openxmlformats.org/package/2006/relationships",
        "http://purl.oclc.org/ooxml/package/relationships")
    private val idPattern = Regex("[A-Za-z_][A-Za-z0-9_.-]{0,127}")
    private data class Reference(val id: String,val label: String?,val hidden: Boolean)
    private data class Relationship(val type: String,val target: String,val internal: Boolean)
    data class Part(val index: Int,val count: Int,val name: String,val text: TextPreview,
                    val label: String = name,val hidden: Boolean = false,val available: Boolean = true)
    private data class Target(val name: String,val readable: Boolean)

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
        fun <T> parsePart(path: String,parse: (ByteArray) -> T): T {
            check(cancelled)
            val member = members.singleOrNull { !it.directory && it.name == path }
                ?: throw IOException("Missing Office relationship part")
            if (member.bytes !in 1L..MAX_XML_BYTES.toLong()) throw IOException("Office part size bound")
            val bytes = load(path)
            try { return parse(bytes) } finally { bytes.fill(0) }
        }
        val xlsx = kind == OfficePackagePreview.Kind.XLSX
        val refs = parsePart(kind.mainPart) { references(it,xlsx,cancelled) }
        val relPath = kind.root+"_rels/"+kind.mainPart.substringAfterLast('/')+".rels"
        val rels = parsePart(relPath) { relationships(it,cancelled) }
        fun target(rel: Relationship,expected: String): Target {
            if (!rel.internal || officeRelNs.none { rel.type == "$it/$expected" })
                throw IOException("Unsupported Office relationship")
            // Only exact conventional internal ZIP paths, no URL decoding, traversal,
            // fragments, queries, base override or external dereferencing.
            val path = if (rel.target.startsWith('/')) rel.target.substring(1) else kind.root+rel.target
            if (expected == "sharedStrings") {
                if (path != "xl/sharedStrings.xml") throw IOException("Unsupported shared strings part")
            } else if (!(if (expected == "chartsheet") chartPattern else pattern).matches(path))
                throw IOException("Unsupported Office part path")
            val member = members.singleOrNull { !it.directory && it.name == path }
                ?: throw IOException("Missing referenced Office part")
            return Target(path,expected != "chartsheet" && member.bytes in 1L..MAX_XML_BYTES.toLong() &&
                ZipExtractionPolicy.eligible(member))
        }
        if (index !in refs.indices) throw IOException("Office part selection outside bound")
        val parts = refs.map { ref ->
            check(cancelled)
            val rel = rels[ref.id] ?: throw IOException("Missing Office relationship")
            val expected = if (xlsx && officeRelNs.any { rel.type == "$it/chartsheet" }) "chartsheet"
                else if (xlsx) "worksheet" else "slide"
            target(rel,expected)
        }
        if (parts.map { it.name }.toSet().size != parts.size) throw IOException("Duplicate Office target")
        val selected = parts[index]
        val name = selected.name
        val label = refs[index].label ?: name
        val hidden = refs[index].hidden
        if (!selected.readable) {
            check(cancelled)
            return Part(index,parts.size,name,TextPreview("",false),label,hidden,available=false)
        }
        val text = if (xlsx) {
            val sharedRefs = rels.values.filter { rel -> officeRelNs.any { rel.type == "$it/sharedStrings" } }
            if (sharedRefs.size > 1) throw IOException("Ambiguous shared strings")
            val shared = sharedRefs.singleOrNull()?.let { rel ->
                val sharedTarget = target(rel,"sharedStrings")
                if (!sharedTarget.readable) {
                    check(cancelled)
                    return Part(index,parts.size,name,TextPreview("",false),label,hidden,available=false)
                }
                parsePart(sharedTarget.name) { sharedStrings(it,cancelled) }
            } ?: emptyList()
            parsePart(name) { sheet(it,shared,cancelled) }
        } else parsePart(name) { slide(it,cancelled) }
        check(cancelled)
        return Part(index,parts.size,name,text,label,hidden)
    }

    private fun references(bytes: ByteArray,xlsx: Boolean,cancelled: () -> Boolean): List<Reference> {
        val result = ArrayList<Reference>()
        val ids = HashSet<String>()
        val labels = HashSet<String>()
        val section = if (xlsx) "sheets" else "sldIdLst"
        val item = if (xlsx) "sheet" else "sldId"
        var seen = false
        val handler = object : Handler(if (xlsx) "workbook" else "presentation",
            if (xlsx) sheetNs else slideNs,cancelled) {
            override fun start(uri: String,name: String,a: Attributes) {
                if (uri != namespace) return
                if (depth == 2 && name == section) {
                    if (seen) throw SAXException("Duplicate Office part list")
                    seen = true
                }
                if (depth != 3 || name != item || !at(1,namespace,section)) return
                val id = officeRelNs.mapNotNull { a.getValue(it,"id") }.singleOrNull()
                    ?: throw SAXException("Missing or ambiguous Office relationship ID")
                if (result.size >= MAX_PARTS || !idPattern.matches(id) || !ids.add(id))
                    throw SAXException("Office reference bound or duplicate")
                val label = if (xlsx) {
                    val value = a.getValue("name") ?: throw SAXException("Missing sheet name")
                    if (value.length !in 1..128 || !labels.add(value.uppercase(java.util.Locale.ROOT)))
                        throw SAXException("Invalid or duplicate sheet name")
                    DisplayLabel.safe(value)
                } else null
                val state = if (xlsx) a.getValue("state") ?: "visible" else "visible"
                if (state !in setOf("visible","hidden","veryHidden")) throw SAXException("Invalid sheet state")
                result.add(Reference(id,label,state != "visible"))
            }
        }
        parse(bytes,handler,cancelled)
        if (!seen || result.isEmpty()) throw IOException("Missing Office part list")
        return result
    }

    private fun relationships(bytes: ByteArray,cancelled: () -> Boolean): Map<String,Relationship> {
        val result = LinkedHashMap<String,Relationship>()
        val handler = object : Handler("Relationships",packageRelNs,cancelled) {
            override fun start(uri: String,name: String,a: Attributes) {
                if (depth == 1) return
                if (depth != 2 || uri != namespace || name != "Relationship")
                    throw SAXException("Invalid Office relationship structure")
                val id = a.getValue("Id") ?: throw SAXException("Missing relationship ID")
                val type = a.getValue("Type") ?: throw SAXException("Missing relationship type")
                val target = a.getValue("Target") ?: throw SAXException("Missing relationship target")
                val mode = a.getValue("TargetMode") ?: "Internal"
                if (!idPattern.matches(id) || type.length !in 1..512 || target.length !in 1..1024 ||
                    mode !in setOf("Internal","External") || result.size >= 512 ||
                    result.put(id,Relationship(type,target,mode == "Internal")) != null)
                    throw SAXException("Invalid or duplicate Office relationship")
            }
        }
        parse(bytes,handler,cancelled)
        return result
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
            if (depth >= 128 || attributes.getValue("http://www.w3.org/XML/1998/namespace","base") != null)
                throw SAXException("Office XML depth or base override")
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
