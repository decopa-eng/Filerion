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
