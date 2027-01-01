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
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }
    private fun sheet(cells: String) = """<worksheet xmlns="$s"><sheetData><row>$cells</row></sheetData></worksheet>"""
    private fun slide(text: String) = """<p:sld xmlns:p="$p" xmlns:a="$a"><p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>$text</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>"""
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
    }
    @Test fun verifiedArchiveNavigatesConventionalPartsAndRejectsChangedBytes() {
        fun archive(second: String): ByteArray = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zip ->
                for ((name,value) in listOf("[Content_Types].xml" to "<types/>","_rels/.rels" to "<rels/>",
                    "ppt/presentation.xml" to "<presentation/>","ppt/slides/slide10.xml" to slide(second),
                    "ppt/slides/slide2.xml" to slide("first"))) {
                    zip.putNextEntry(ZipEntry(name)); zip.write(value.toByteArray()); zip.closeEntry()
                }
            }
        }.toByteArray()
        val bytes = archive("second")
        val workspace = ZipPreviewWorkspace(temp.newFolder().toPath())
        val first = workspace.readOfficeText({ ByteArrayInputStream(bytes) },bytes.size.toLong(),
            OfficePackagePreview.Kind.PPTX,0,null,{ false })
        assertEquals("ppt/slides/slide2.xml",first.value.name)
        assertEquals(2,first.value.count)
        assertEquals("first",first.value.text.text)
        val second = workspace.readOfficeText({ ByteArrayInputStream(bytes) },bytes.size.toLong(),
            OfficePackagePreview.Kind.PPTX,1,first.evidence,{ false })
        assertEquals("second",second.value.text.text)
        val changed = archive("changed")
        reject { workspace.readOfficeText({ ByteArrayInputStream(changed) },changed.size.toLong(),
            OfficePackagePreview.Kind.PPTX,1,first.evidence,{ false }) }
    }
}
