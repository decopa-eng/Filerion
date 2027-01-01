package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DocxTextPreviewTest {
    @get:Rule val temp = TemporaryFolder()
    private fun xml(body: String) =
        """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$body</w:body></w:document>"""
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }
    @Test fun readsConventionalBodyFromVerifiedArchiveAndCleansSlot() {
        val root = temp.newFolder().toPath()
        val payload = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zip ->
                for ((name,value) in listOf("[Content_Types].xml" to "marker",
                    "_rels/.rels" to "marker", "word/document.xml" to
                    xml("<w:p><w:r><w:t>Merhaba &amp; dünya</w:t><w:tab/><w:t>Türkçe</w:t></w:r></w:p><w:p><w:r><w:t>İkinci</w:t></w:r></w:p>"),
                    "word/header1.xml" to "not body")) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(value.toByteArray())
                    zip.closeEntry()
                }
            }
        }.toByteArray()
        val result = ZipPreviewWorkspace(root).readDocxText({ ByteArrayInputStream(payload) },payload.size.toLong(),{ false })
        assertEquals("Merhaba & dünya\tTürkçe\nİkinci",result.text)
        assertFalse(result.truncated)
        val found = requireNotNull(PreviewFind.findSection(result,"dünya"))
        assertEquals(1,found.count)
        assertEquals("dünya",result.text.substring(found.highlights.single().start,found.highlights.single().end))
        assertFalse(found.partial)
        assertEquals(0,requireNotNull(PreviewFind.findSection(result,"DÜNYA")).count)
        assertNull(result.sourceSha256)
        assertFalse(Files.exists(root.resolve("preview.zip")))
        val entry = DirectoryEntry("id","example.docx",OfficePackagePreview.Kind.DOCX.mime,payload.size.toLong(),null)
        val listing = DirectoryResult.Entries(listOf(entry),true)
        assertTrue(DocxTextPreview.eligible(entry,listing))
        assertFalse(DocxTextPreview.eligible(entry.copy(),listing))
    }

    @Test fun rejectsDeclarationsMalformedWrongNamespaceDepthAndCancellation() {
        for (bad in listOf("<!DOCTYPE x SYSTEM 'file:///not-read'>"+xml(""),
            xml("<w:p>"), "<document><body/></document>", xml("<w:r>".repeat(129)+"</w:r>".repeat(129)))) {
            reject { DocxTextPreview.parse(bad.toByteArray()) }
        }
        reject { DocxTextPreview.parse(byteArrayOf(0xc0.toByte(),0xaf.toByte())) }
        reject { DocxTextPreview.parse(xml("").toByteArray()) { true } }
    }

    @Test fun truncatesDisplayWithoutIgnoringMalformedTail() {
        val large = "x".repeat(DocxTextPreview.MAX_CHARS+20)
        val result = DocxTextPreview.parse(xml("<w:p><w:r><w:t>$large</w:t></w:r></w:p>").toByteArray())
        assertEquals(DocxTextPreview.MAX_CHARS,result.text.length)
        assertTrue(result.truncated)
        val found = requireNotNull(PreviewFind.findSection(result,"x"))
        assertEquals(DocxTextPreview.MAX_CHARS,found.count)
        assertEquals(PreviewFind.MAX_HIGHLIGHTS,found.highlights.size)
        assertTrue(found.partial)
        assertNull(PreviewFind.findSection(result,""))
        reject { DocxTextPreview.parse(xml("<w:t>$large</w:t><w:p>").toByteArray()) }
    }
}
