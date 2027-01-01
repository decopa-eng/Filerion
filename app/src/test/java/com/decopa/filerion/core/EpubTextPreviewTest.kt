package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EpubTextPreviewTest {
    @get:Rule val temp = TemporaryFolder()
    private fun book(href: String = "b.xhtml",chapter: String = "<p>İkinci</p>",encrypted: Boolean = false): ByteArray {
        val mime = "application/epub+zip".toByteArray()
        return ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zip ->
                zip.putNextEntry(ZipEntry("mimetype").apply {
                    method = ZipEntry.STORED
                    size = mime.size.toLong()
                    compressedSize = size
                    crc = CRC32().apply { update(mime) }.value
                })
                zip.write(mime)
                zip.closeEntry()
                val parts = linkedMapOf(
                    "META-INF/container.xml" to """<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OPS/book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
                    "OPS/book.opf" to """<package xmlns="http://www.idpf.org/2007/opf"><manifest><item id="a" href="a.xhtml" media-type="application/xhtml+xml"/><item id="b" href="$href" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="b"/><itemref idref="a"/></spine></package>""",
                    "OPS/a.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml"><body><p>Birinci</p></body></html>""",
                    "OPS/b.xhtml" to """<!DOCTYPE html><html xmlns="http://www.w3.org/1999/xhtml"><head><title>Hidden</title></head><body>$chapter<script>not shown</script><style>not shown</style></body></html>""")
                if (encrypted) parts["META-INF/encryption.xml"] = "unsupported"
                for ((name,value) in parts) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(value.toByteArray())
                    zip.closeEntry()
                }
            }
        }.toByteArray()
    }
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }
    @Test fun followsSpineAndBindsNavigationToExactArchive() {
        val root = temp.newFolder().toPath()
        val workspace = ZipPreviewWorkspace(root)
        val bytes = book()
        fun read(index: Int,approved: StagedCopyEvidence? = null,source: ByteArray = bytes) =
            workspace.readEpubText({ ByteArrayInputStream(source) },source.size.toLong(),index,approved,{ false })
        val first = read(0)
        assertEquals(EpubTextPreview.Chapter(0,2,TextPreview("İkinci",false)),first.value)
        val second = read(1,first.evidence)
        assertEquals(EpubTextPreview.Chapter(1,2,TextPreview("Birinci",false)),second.value)
        assertEquals(first.evidence,second.evidence)
        assertEquals(first,read(0,second.evidence))
        reject { read(-1,first.evidence) }
        reject { read(1,first.evidence,book(chapter="<p>Changed</p>")) }
        reject { read(2) }
        assertFalse(Files.exists(root.resolve("preview.zip")))
        val entry = DirectoryEntry("id","test.epub","application/epub+zip",bytes.size.toLong(),null)
        val listing = DirectoryResult.Entries(listOf(entry),true)
        assertTrue(EpubTextPreview.eligible(entry,listing))
        assertFalse(EpubTextPreview.eligible(entry.copy(),listing))
    }
    @Test fun rejectsExternalTraversalEncryptionAndDeclarations() {
        val workspace = ZipPreviewWorkspace(temp.newFolder().toPath())
        for (bytes in listOf(book(href="https://example.org/b.xhtml"),book(href="../b.xhtml"),
            book(href="b%2exhtml"),book(encrypted=true),book(chapter="<!ENTITY bad 'bad'><p>bad</p>"))) {
            reject { workspace.readEpubText({ ByteArrayInputStream(bytes) },null,0,null,{ false }) }
        }
    }
    @Test fun boundsTextAndRejectsMalformedTailAndCancellation() {
        val workspace = ZipPreviewWorkspace(temp.newFolder().toPath())
        val large = "x".repeat(EpubTextPreview.MAX_CHARS+20)
        val bytes = book(chapter="<p>$large</p>")
        val result = workspace.readEpubText({ ByteArrayInputStream(bytes) },null,0,null,{ false }).value.text
        assertEquals(EpubTextPreview.MAX_CHARS,result.text.length)
        assertTrue(result.truncated)
        assertEquals(EpubTextPreview.MAX_CHARS,PreviewFind.findSection(result,"x")?.count)
        assertTrue(requireNotNull(PreviewFind.findSection(result,"x")).partial)
        reject { workspace.readEpubText({ ByteArrayInputStream(book(chapter="<p>$large")) },null,0,null,{ false }) }
        reject { workspace.readEpubText({ ByteArrayInputStream(bytes) },null,0,null,{ true }) }
    }
}
