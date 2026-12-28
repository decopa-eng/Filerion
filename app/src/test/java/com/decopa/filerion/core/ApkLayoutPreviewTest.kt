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

class ApkLayoutPreviewTest {
    @get:Rule val temp = TemporaryFolder()
    private fun member(name: String, bytes: Long = 1) =
        ZipMember(name,false,bytes,bytes,0,0)
    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected APK layout") } catch (_: IOException) { }
    }

    @Test fun actualArchiveIndexReportsOnlyNamedLayoutAndCleansPrivateStage() {
        val source=ByteArrayOutputStream()
        ZipOutputStream(source).use { zip ->
            for (name in listOf("AndroidManifest.xml","classes.dex","classes2.dex","classes10.dex",
                "classes1.dex","assets/classes.dex","resources.arsc","lib/arm64-v8a/libx.so",
                "lib/arm64-v8a/liby.so","lib/unknown/libz.so","lib/x86_64/libx.so",
                "META-INF/TEST.SF","META-INF/TEST.RSA","META-INF/nested/TEST.RSA")) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(1)
                zip.closeEntry()
            }
        }
        val bytes=source.toByteArray()
        val dir=temp.newFolder().toPath()
        val members=ZipPreviewWorkspace(dir).read({ ByteArrayInputStream(bytes) },bytes.size.toLong())
        assertEquals(ApkLayout(14,3,true,4,listOf("arm64-v8a","x86_64"),1,2),
            ApkLayoutPreview.inspect(members))
        assertEquals(0,dir.toFile().list()!!.size)
        // Manifest-only/resource split candidate is not assumed executable.
        assertEquals(0,ApkLayoutPreview.inspect(listOf(member("AndroidManifest.xml"))).dexEntries)
    }

    @Test fun missingManifestAmbiguousMetadataAndCancellationAreRejected() {
        denied { ApkLayoutPreview.inspect(listOf(member("classes.dex"))) }
        denied { ApkLayoutPreview.inspect(listOf(member("AndroidManifest.xml",0))) }
        denied { ApkLayoutPreview.inspect(listOf(member("AndroidManifest.xml"),member("AndroidManifest.xml"))) }
        denied { ApkLayoutPreview.inspect(List(ZipMetadataIndex.MAX_ENTRIES+1) { member("AndroidManifest.xml") }) }
        denied { ApkLayoutPreview.inspect(listOf(member("AndroidManifest.xml")),{ true }) }
        val a=DirectoryEntry("id","sample.APK","application/octet-stream",100,null)
        val listing=DirectoryResult.Entries(listOf(a),false)
        assertTrue(ApkLayoutPreview.eligible(a,listing))
        assertFalse(ApkLayoutPreview.eligible(a.copy(),listing))
        val huge=a.copy(sizeBytes=ZipMetadataIndex.MAX_ARCHIVE+1)
        assertFalse(ApkLayoutPreview.eligible(huge,DirectoryResult.Entries(listOf(huge),true)))
    }
}
