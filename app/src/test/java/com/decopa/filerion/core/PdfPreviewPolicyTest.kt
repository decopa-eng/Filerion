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
        assertEquals(0,PdfPreviewPolicy.pageIndex("1",10000))
        assertEquals(9999,PdfPreviewPolicy.pageIndex("10000",10000))
        assertEquals(3,PdfPreviewPolicy.pageIndex("4",4))
        for (bad in listOf("","0","-1","+1"," 1","1 ","1.0","١","10001","999999","1\n"))
            assertNull(bad,PdfPreviewPolicy.pageIndex(bad,10000))
        assertNull(PdfPreviewPolicy.pageIndex("5",4))
        assertNull(PdfPreviewPolicy.pageIndex("1",0))
        assertNull(PdfPreviewPolicy.pageIndex("1",10001))
        PdfPreviewPolicy.checkRenderDeadline(100,100)
        PdfPreviewPolicy.checkRenderDeadline(100,20099)
        reject { PdfPreviewPolicy.checkRenderDeadline(100,20100) }
        reject { PdfPreviewPolicy.checkRenderDeadline(100,20101) }
        reject { PdfPreviewPolicy.checkRenderDeadline(100,99) }
        assertEquals(PreviewDimensions(400,600),PdfPreviewPolicy.displayDimensions(600,900,400,false))
        assertEquals(PreviewDimensions(800,1200),PdfPreviewPolicy.displayDimensions(600,900,400,true))
        assertEquals(PreviewDimensions(800,400),PdfPreviewPolicy.displayDimensions(900,450,400,true))
        assertEquals(PreviewDimensions(4096,2048),PdfPreviewPolicy.displayDimensions(1024,512,Int.MAX_VALUE,true))
        assertEquals(PreviewDimensions(4,4096),PdfPreviewPolicy.displayDimensions(1,1024,1000,true))
        assertEquals(PreviewDimensions(4096,4),PdfPreviewPolicy.displayDimensions(1024,1,10000,true))
        assertEquals(PreviewDimensions(1,1),PdfPreviewPolicy.displayDimensions(1024,1,1,false))
        for (width in listOf(1,2,127,512,1024)) for (height in listOf(1,2,127,512,1024))
            for (viewport in listOf(1,320,1080,Int.MAX_VALUE)) {
                val normal = PdfPreviewPolicy.displayDimensions(width,height,viewport,false)
                val zoomed = PdfPreviewPolicy.displayDimensions(width,height,viewport,true)
                assertTrue(normal.width in 1..minOf(viewport,2048))
                assertTrue(normal.height in 1..2048)
                assertEquals(normal.width*2,zoomed.width)
                assertEquals(normal.height*2,zoomed.height)
            }
    }

    @Test fun reentrantReadAndCleanupCannotRemoveActivePdfStage() {
        val root = temp.newFolder().toPath()
        val workspace = PdfPreviewWorkspace(root)
        val bytes = byteArrayOf(1,2,3)
        workspace.read({ ByteArrayInputStream(bytes) },3,null,{ false }) { path,_ ->
            reject { workspace.clearDisposable() }
            reject {
                workspace.read({ error("Nested source must not open") },3,null,{ false }) { _,_ ->
                    fail("Nested render")
                }
            }
            assertArrayEquals(bytes,Files.readAllBytes(path))
        }
        assertFalse(Files.exists(root.resolve("preview.pdf")))
        workspace.read({ ByteArrayInputStream(bytes) },3,null,{ false }) { path,_ ->
            assertArrayEquals(bytes,Files.readAllBytes(path))
        }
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
