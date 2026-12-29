package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfficePackagePreviewTest {
    @get:Rule val temp = TemporaryFolder()
    private fun member(name: String, size: Long = 1) = ZipMember(name,false,size,size,0,0)
    private fun reject(action: () -> Unit) {
        try { action(); fail("Expected rejection") } catch (_: IOException) { }
    }

    @Test fun actualPackagesExposeOnlyConventionalNamesAndCleanStage() {
        for (kind in OfficePackagePreview.Kind.entries) {
            val output = ByteArrayOutputStream()
            ZipOutputStream(output).use { zip ->
                for (name in listOf("[Content_Types].xml","_rels/.rels",kind.mainPart,
                    kind.root+"_rels/main.xml.rels",kind.root+"media/image.png",
                    kind.root+"embeddings/object.bin",kind.root+"vbaProject.bin")) {
                    zip.putNextEntry(ZipEntry(name))
                    // Deliberately not valid XML, image or executable payload:
                    // this is a metadata-only observation.
                    zip.write(1)
                    zip.closeEntry()
                }
            }
            val bytes = output.toByteArray()
            val dir = temp.newFolder().toPath()
            val members = ZipPreviewWorkspace(dir).read({ ByteArrayInputStream(bytes) },bytes.size.toLong())
            assertEquals(OfficePackagePreview.Layout(kind,7,7,2,1,1,1),
                OfficePackagePreview.inspect(kind,members))
            assertEquals(0,dir.toFile().list()!!.size)
            val entry = DirectoryEntry("id","file"+kind.extension,kind.mime,bytes.size.toLong(),null)
            assertEquals(kind,OfficePackagePreview.kind(entry,DirectoryResult.Entries(listOf(entry),false)))
        }
    }

    @Test fun misleadingAmbiguousMissingAndCancelledPackagesAreRejected() {
        val kind = OfficePackagePreview.Kind.DOCX
        val valid = listOf(member("[Content_Types].xml"),member("_rels/.rels"),member(kind.mainPart))
        reject { OfficePackagePreview.inspect(kind,valid.dropLast(1)) }
        reject { OfficePackagePreview.inspect(kind,valid.dropLast(1)+member(kind.mainPart,0)) }
        reject { OfficePackagePreview.inspect(kind,valid+member(kind.mainPart)) }
        reject { OfficePackagePreview.inspect(kind,valid+member("xl/workbook.xml")) }
        reject { OfficePackagePreview.inspect(kind,valid,{ true }) }
        reject { OfficePackagePreview.inspect(kind,List(ZipMetadataIndex.MAX_ENTRIES+1) { member("x") }) }
        val entry = DirectoryEntry("id","sample.docx",kind.mime,100,null)
        val listing = DirectoryResult.Entries(listOf(entry),false)
        assertNull(OfficePackagePreview.kind(entry.copy(),listing))
        assertNull(OfficePackagePreview.kind(entry,listing.copy(entries=listOf(entry,entry.copy()))))
        for (bad in listOf(entry.copy(displayName="sample.docm"),entry.copy(mimeType="application/zip"),
            entry.copy(sizeBytes=21),entry.copy(sizeBytes=ZipMetadataIndex.MAX_ARCHIVE+1))) {
            assertNull(OfficePackagePreview.kind(bad,listing.copy(entries=listOf(bad))))
        }
    }
}
