package com.decopa.filerion.core

import java.io.IOException
import java.io.InterruptedIOException
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class SubtreeAnalysisTest {
    private fun folder(id: String) = DirectoryEntry(id,id,"vnd.android.document/directory",null,null)
    private fun file(id: String, size: Long? = 3) = DirectoryEntry(id,id,"text/plain",size,null)
    private fun listing(vararg entries: DirectoryEntry, complete: Boolean = true) =
        DirectoryResult.Entries(entries.toList(),complete)
    private fun scan(list: (FolderTrail) -> DirectoryResult) =
        SubtreeAnalysis.scan(FolderTrail.root(),{ false },{ false },list)

    @Test fun nestedTotalsAndBudgetsNeverClaimMoreThanObserved() {
        val first = folder("a")
        val result = scan { trail ->
            when (trail.currentId) {
                null -> listing(first,file("root"))
                "a" -> listing(file("child",5),file("unknown",null))
                else -> error("Unexpected query")
            }
        }
        assertEquals(2,result.queriedFolders)
        assertEquals(4,result.storage.loaded)
        assertEquals(BigInteger.valueOf(8),result.storage.knownBytes)
        assertEquals(1,result.storage.unknownSizes)
        assertTrue(result.storage.complete)
        val partial = scan { listing(first,file("root"),complete=false) }
        assertEquals(1,partial.queriedFolders)
        assertFalse(partial.storage.complete)
        val depth = scan { listing(folder("folder"+it.depth)) }
        assertEquals(SubtreeAnalysis.MAX_DEPTH+1,depth.queriedFolders)
        assertFalse(depth.storage.complete)
        val wide = scan { trail ->
            if (trail.depth == 0) DirectoryResult.Entries(List(40) { folder("f"+it) },true)
            else listing()
        }
        assertEquals(SubtreeAnalysis.MAX_FOLDERS,wide.queriedFolders)
        assertFalse(wide.storage.complete)
        val capped = scan { trail ->
            if (trail.depth == 0) listing(first)
            else DirectoryResult.Entries(List(512) { file("f"+it) },true)
        }
        assertEquals(512,capped.storage.loaded)
        assertFalse(capped.storage.complete)
        var timed = false
        val expired = SubtreeAnalysis.scan(FolderTrail.root(),{ false },{ timed }) {
            timed = true
            listing(first)
        }
        assertEquals(1,expired.queriedFolders)
        assertFalse(expired.storage.complete)

        val chosen = folder("chosen")
        val empty = folder("empty")
        val nested = folder("nested")
        val leaf = file("leaf",5)
        val direct = file("direct",3)
        val rootListing = listing(chosen).copy(treeIdentity=TreeListingIdentity("p","root","root","root"))
        fun bound(trail: FolderTrail,vararg rows: DirectoryEntry) =
            listing(*rows).copy(treeIdentity=TreeListingIdentity("p","root",
                requireNotNull(trail.currentId),trail.parentId ?: "root"))
        fun build(list: (FolderTrail) -> DirectoryResult) =
            FolderCopyPlan.build(FolderTrail.root(),rootListing,chosen,{false},{false},list)
        val copy = build { trail ->
            when (trail.currentId) {
                "chosen" -> bound(trail,empty,nested,direct)
                "nested" -> bound(trail,leaf)
                "empty" -> bound(trail)
                else -> error("Foreign folder")
            }
        }
        assertEquals(3,copy.folders.size)
        assertEquals(8L,copy.bytes)
        assertEquals(listOf(direct,leaf),copy.files.map { it.entry })
        assertEquals(listOf("chosen","nested"),copy.files.last().parent.labels())
        assertTrue(copy.folders.any { it.currentId == "empty" })
        val item = copy.files.last()
        val fresh = bound(item.parent,leaf.copy())
        assertSame(fresh.entries.single(),item.reobserve(fresh))
        assertNull(item.reobserve(fresh.copy(complete=false)))
        assertNull(item.reobserve(bound(item.parent,leaf.copy(sizeBytes=6))))
        assertNull(item.reobserve(fresh.copy(treeIdentity=null)))
        fun refused(action: () -> Unit) {
            try { action(); fail("Unsafe folder plan") } catch (_: IOException) {}
        }
        refused { build { bound(it,leaf).copy(complete=false) } }
        refused { build { listing(leaf) } }
        refused { build { bound(it,file("root")) } }
        refused { build { bound(it,leaf,leaf.copy(documentId="other",displayName="LEAF")) } }
        refused { build { bound(it,file("unknown",null)) } }
        refused { build { bound(it,*List(33) { n -> file("item$n",1) }.toTypedArray()) } }
        refused { build { bound(it,*List(5) { n -> file("big$n",ExportPolicy.MAX_BYTES) }.toTypedArray()) } }
        refused { build { bound(it,folder("chosen")) } }
        refused { FolderCopyPlan.build(FolderTrail.root(),rootListing,chosen,{true},{false}) {
            error("Cancelled plan queried")
        } }
    }

    @Test fun duplicateIdentityDeniedScopeAndCancellationNeverReturnEarlierReport() {
        fun rejected(block: () -> Unit) {
            try { block(); fail("Expected refusal") } catch (_: IOException) { }
        }
        rejected { scan { trail -> if (trail.depth == 0) listing(folder("a"),file("same")) else listing(file("same")) } }
        rejected { scan { listing(folder("a")) } }
        // The final row is beyond the global retained cap but already observed.
        // It must invalidate the entire report, not disappear behind clipping.
        rejected {
            scan { trail ->
                if (trail.depth == 0) listing(folder("a"),file("same"))
                else DirectoryResult.Entries(List(511) { file("f"+it) } + file("same"),true)
            }
        }
        try {
            scan { trail ->
                if (trail.depth == 0) listing(folder("a"),file("root"))
                else DirectoryResult.Failure(ListingFailure.DENIED)
            }
            fail("Denied scope")
        } catch (_: SecurityException) { }
        var cancelled = false
        try {
            SubtreeAnalysis.scan(FolderTrail.root(),{ cancelled },{ false }) {
                cancelled = true
                listing(file("root"))
            }
            fail("Cancelled scan")
        } catch (_: InterruptedIOException) { }
    }
}
