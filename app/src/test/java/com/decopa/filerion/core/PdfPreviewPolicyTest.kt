package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfPreviewPolicyTest {
    @get:Rule val temp = TemporaryFolder()
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }
    @Test fun exactObservedPdfAndPageBounds() {
        val row = DirectoryEntry("opaque","document.pdf","application/pdf",12,null)
        val snapshot = DirectoryResult.Entries(listOf(row),true)
        assertTrue(PdfPreviewPolicy.eligible(row,snapshot))
        assertFalse(PdfPreviewPolicy.eligible(row.copy(),snapshot))
        val huge = row.copy(sizeBytes=PdfPreviewPolicy.MAX_BYTES+1)
        assertFalse(PdfPreviewPolicy.eligible(huge,DirectoryResult.Entries(listOf(huge),true)))
        PdfPreviewPolicy.checkPage(0,1)
        PdfPreviewPolicy.checkPage(9999,10000)
        reject { PdfPreviewPolicy.checkPage(-1,1) }
        reject { PdfPreviewPolicy.checkPage(1,1) }
        reject { PdfPreviewPolicy.checkPage(0,10001) }
    }

    @Test fun privateSlotIsVerifiedBoundToDigestAndRemovedOnFailure() {
        val root = temp.newFolder().toPath()
        val workspace = PdfPreviewWorkspace(root)
        val bytes = byteArrayOf(1,2,3)
        val evidence = workspace.read({ ByteArrayInputStream(bytes) },3,null,{ false }) { path,digest ->
            assertArrayEquals(bytes,Files.readAllBytes(path))
            digest
        }
        assertFalse(Files.exists(root.resolve("preview.pdf")))
        reject {
            workspace.read({ ByteArrayInputStream(byteArrayOf(1,2,4)) },3,evidence,{ false }) { _,_ ->
                fail("Changed digest")
            }
        }
        reject {
            workspace.read({ ByteArrayInputStream(bytes) },3,evidence,{ false }) { _,_ ->
                throw IOException("Renderer rejected")
            }
        }
        assertFalse(Files.exists(root.resolve("preview.pdf")))
        var stopped = false
        reject {
            workspace.read({ ByteArrayInputStream(bytes) },3,evidence,{ stopped }) { _,_ -> stopped = true }
        }
        assertFalse(Files.exists(root.resolve("preview.pdf")))
    }
}
