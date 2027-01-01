package com.decopa.filerion.core

import java.io.IOException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfficePartTextPreviewTest {
    @get:Rule val temp = TemporaryFolder()
    private val s = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private val p = "http://schemas.openxmlformats.org/presentationml/2006/main"
    private val a = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private val r = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private val pr = "http://schemas.openxmlformats.org/package/2006/relationships"
    private fun rels(body: String) = """<Relationships xmlns="$pr">$body</Relationships>"""
    private fun rel(id: String,type: String,target: String,extra: String="") =
        """<Relationship Id="$id" Type="$r/$type" Target="$target" $extra/>"""
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }
    private fun sheet(cells: String) = """<worksheet xmlns="$s"><sheetData><row>$cells</row></sheetData></worksheet>"""
    private fun slide(text: String) = """<p:sld xmlns:p="$p" xmlns:a="$a"><p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>$text</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>"""
    @Test fun workbookNamesOrderHiddenAndInternalRelationshipsAreEnforced() {
        val workbook = """<workbook xmlns="$s" xmlns:r="$r"><sheets><sheet name="Budget" sheetId="7" r:id="rB" state="hidden"/><sheet name="Summary" sheetId="1" r:id="rA"/></sheets></workbook>"""
        val entries = linkedMapOf("[Content_Types].xml" to "<types/>","_rels/.rels" to "<rels/>",
            "xl/workbook.xml" to workbook,
            "xl/_rels/workbook.xml.rels" to rels(rel("rA","worksheet","worksheets/sheet1.xml")+
                rel("rB","worksheet","worksheets/sheet7.xml")+rel("rS","sharedStrings","sharedStrings.xml")),
            "xl/worksheets/sheet1.xml" to sheet("""<c r="A1"><v>1</v></c>"""),
            "xl/worksheets/sheet7.xml" to sheet("""<c r="A1" t="s"><v>0</v></c>"""),
            "xl/sharedStrings.xml" to """<sst xmlns="$s"><si><t>Text</t></si></sst>""",
            "xl/worksheets/sheet2.xml" to sheet("""<c r="A1"><v>9</v></c>"""))
        fun read(index: Int): OfficePartTextPreview.Part {
            val members = entries.map { (name,value) ->
                val size = value.toByteArray().size.toLong()
                ZipMember(name,false,size,size,0,0)
            }
            return OfficePartTextPreview.read(OfficePackagePreview.Kind.XLSX,members,index,{false}) {
                entries.getValue(it).toByteArray()
            }
        }
        val first = read(0)
        assertEquals("Budget",first.label)
        assertTrue(first.hidden)
        assertEquals("A1: Text",first.text.text)
        assertEquals(2,first.count)
        assertEquals("Summary",read(1).label)
        assertFalse(read(1).hidden)
        val key = "xl/_rels/workbook.xml.rels"
        val valid = entries.getValue(key)
        // Unsupported chart and oversized parts stay in order and are not opened.
        entries["xl/workbook.xml"] = workbook.replace("</sheets>",
            """<sheet name="Chart" sheetId="8" r:id="rC"/><sheet name="Large" sheetId="9" r:id="rL"/></sheets>""")
        entries[key] = valid.replace("</Relationships>",rel("rC","chartsheet","chartsheets/sheet8.xml")+
            rel("rL","worksheet","worksheets/sheet9.xml")+"</Relationships>")
        entries["xl/chartsheets/sheet8.xml"] = "not parsed"
        entries["xl/worksheets/sheet9.xml"] = "x".repeat(OfficePartTextPreview.MAX_XML_BYTES+1)
        assertEquals(4,read(0).count)
        assertFalse(read(2).available)
        assertEquals("Chart",read(2).label)
        assertFalse(read(3).available)
        assertEquals("Summary",read(1).label)
        entries["xl/workbook.xml"] = workbook
        entries[key] = valid.replace("worksheets/sheet7.xml","../worksheets/sheet7.xml")
        reject { read(0) }
        entries[key] = valid.replace("Target=\"worksheets/sheet7.xml\"","Target=\"worksheets/sheet7.xml\" TargetMode=\"External\"")
        reject { read(0) }
        entries[key] = valid.replace("worksheets/sheet7.xml","worksheets/sheet1.xml")
        reject { read(0) }
        entries[key] = valid.replace("Id=\"rB\"","Id=\"rA\"")
        reject { read(0) }
    }

    @Test fun sheetResolvesLiteralStringsAndCachedFormulaOnly() {
        val shared = OfficePartTextPreview.sharedStrings("""<sst xmlns="$s"><si><t>Türkçe</t><r><t> metin</t></r><rPh><t>hidden</t></rPh></si></sst>""".toByteArray())
        val xml = sheet("""<c r="A1" t="s"><v>0</v></c><c r="B1"><f>EXTERNAL()</f><v>42</v></c><c r="C1" t="inlineStr"><is><r><t>A&amp;B</t></r></is></c>""")
        assertEquals("A1: Türkçe metin\nB1 [f]: 42\nC1: A&B",OfficePartTextPreview.sheet(xml.toByteArray(),shared).text)
        reject { OfficePartTextPreview.sheet(sheet("""<c r="A1" t="s"><v>2</v></c>""").toByteArray(),shared) }
        reject { OfficePartTextPreview.sheet(sheet("""<c r="A1"><v>1</v></c><c r="A1"><v>2</v></c>""").toByteArray(),shared) }
        reject { OfficePartTextPreview.sheet(sheet("""<c r="XFE1"><v>1</v></c>""").toByteArray(),shared) }
    }
    @Test fun slideLiteralTextAndXmlSafetyBounds() {
        assertEquals("Hello & world",OfficePartTextPreview.slide(slide("Hello &amp; world").toByteArray()).text)
        reject { OfficePartTextPreview.slide(("<!DOCTYPE a SYSTEM 'file:///secret'>"+slide("x")).toByteArray()) }
        reject { OfficePartTextPreview.slide("<sld/>".toByteArray()) }
        reject { OfficePartTextPreview.slide(slide("x").toByteArray(),{ true }) }
        val long = OfficePartTextPreview.slide(slide("x".repeat(40000)).toByteArray())
        assertTrue(long.truncated)
        assertEquals(32768,long.text.length)
        val found = requireNotNull(PreviewFind.findSection(long,"xx"))
        assertEquals(16384,found.count)
        assertEquals(128,found.highlights.size)
        assertTrue(found.partial)
    }
    @Test fun verifiedArchiveNavigatesDeclaredPartsAndRejectsChangedBytes() {
        fun archive(second: String): ByteArray = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zip ->
                for ((name,value) in listOf("[Content_Types].xml" to "<types/>","_rels/.rels" to "<rels/>",
                    "ppt/presentation.xml" to """<p:presentation xmlns:p="$p" xmlns:r="$r"><p:sldIdLst><p:sldId id="256" r:id="rId10"/><p:sldId id="257" r:id="rId2"/></p:sldIdLst></p:presentation>""",
                    "ppt/_rels/presentation.xml.rels" to rels(rel("rId2","slide","slides/slide2.xml")+rel("rId10","slide","/ppt/slides/slide10.xml")),
                    "ppt/slides/slide10.xml" to slide(second),
                    "ppt/slides/slide2.xml" to slide("first"),"ppt/slides/slide1.xml" to slide("orphan"))) {
                    zip.putNextEntry(ZipEntry(name)); zip.write(value.toByteArray()); zip.closeEntry()
                }
            }
        }.toByteArray()
        val bytes = archive("second")
        val workspace = ZipPreviewWorkspace(temp.newFolder().toPath())
        val first = workspace.readOfficeText({ ByteArrayInputStream(bytes) },bytes.size.toLong(),
            OfficePackagePreview.Kind.PPTX,0,null,{ false })
        assertEquals("ppt/slides/slide10.xml",first.value.name)
        assertEquals(2,first.value.count)
        assertEquals("second",first.value.text.text)
        val second = workspace.readOfficeText({ ByteArrayInputStream(bytes) },bytes.size.toLong(),
            OfficePackagePreview.Kind.PPTX,1,first.evidence,{ false })
        assertEquals("first",second.value.text.text)
        assertEquals(1,second.value.index)
        assertEquals(first.evidence,second.evidence)
        val previous = workspace.readOfficeText({ ByteArrayInputStream(bytes) },bytes.size.toLong(),
            OfficePackagePreview.Kind.PPTX,0,second.evidence,{ false })
        assertEquals(first,previous)
        reject { workspace.readOfficeText({ ByteArrayInputStream(bytes) },bytes.size.toLong(),
            OfficePackagePreview.Kind.PPTX,2,first.evidence,{ false }) }
        val changed = archive("changed")
        reject { workspace.readOfficeText({ ByteArrayInputStream(changed) },changed.size.toLong(),
            OfficePackagePreview.Kind.PPTX,1,first.evidence,{ false }) }
    }
}
