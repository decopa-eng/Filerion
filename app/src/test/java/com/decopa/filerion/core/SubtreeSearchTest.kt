package com.decopa.filerion.core

import java.io.IOException
import java.io.InterruptedIOException
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class SubtreeSearchTest {
    private fun folder(id: String, name: String = id) =
        DirectoryEntry(id,name,"vnd.android.document/directory",null,null)
    private fun file(id: String, name: String) =
        DirectoryEntry(id,name,"text/plain",3,null)
    private fun listing(vararg rows: DirectoryEntry, complete: Boolean = true) =
        DirectoryResult.Entries(rows.toList(),complete)

    @Test fun literalNestedHitsRetainOpaqueContainingFolderAndLocale() {
        val child = folder("opaque:1","Documents")
        val nested = file("opaque:2","İş.[1].txt")
        val direct = file("opaque:3","İŞ.[1].txt")
        val notRegex = file("opaque:4","İş.x1.txt")
        val report = SubtreeSearch.scan(FolderTrail.root(),"iş.[1]",{ false },{ false },
            { true },{ trail ->
                when (trail.currentId) {
                    null -> listing(child,direct,notRegex)
                    child.documentId -> listing(nested)
                    else -> error("Unexpected provider query")
                }
            },Locale.forLanguageTag("tr-TR"))
        assertEquals(listOf(direct,nested),report.hits.map { it.entry })
        assertNull(report.hits[0].parent.currentId)
        assertEquals(child.documentId,report.hits[1].parent.currentId)
        assertEquals(2,report.queriedFolders)
        assertEquals(4,report.observedRows)
        assertTrue(report.complete)
    }

    @Test fun hitCapIncompletePageAndInvalidQueryAreExplicit() {
        val rows = Array(65) { file("id$it","match$it") }
        val clipped = SubtreeSearch.scan(FolderTrail.root(),"match",{ false },{ false },
            { true },{ listing(*rows) })
        assertEquals(SubtreeSearch.MAX_HITS,clipped.hits.size)
        assertEquals(65,clipped.observedRows)
        assertFalse(clipped.complete)
        val partial = SubtreeSearch.scan(FolderTrail.root(),"match",{ false },{ false },
            { true },{ listing(rows[0],complete=false) })
        assertEquals(1,partial.hits.size)
        assertFalse(partial.complete)
        for (query in listOf("  ","x".repeat(257))) {
            try {
                SubtreeSearch.scan(FolderTrail.root(),query,{ false },{ false },
                    { error("No grant check") },{ error("No provider query") })
                fail("Invalid query")
            } catch (_: IOException) { }
        }
    }

    @Test fun denialCancellationAndAliasNeverPublishEarlierHits() {
        val child = folder("child")
        val hit = file("hit","needle")
        fun run(admitted: (SubtreeSearch.Hit) -> Boolean = { true },
                cancelled: () -> Boolean = { false },
                nested: () -> DirectoryResult): SubtreeSearch.Report =
            SubtreeSearch.scan(FolderTrail.root(),"needle",cancelled,{ false },admitted,
                { if (it.currentId == null) listing(child,hit) else nested() })
        try {
            run(nested = { DirectoryResult.Failure(ListingFailure.DENIED) })
            fail("Denied child")
        } catch (_: SecurityException) { }
        try {
            run(admitted = { false },nested = { error("No later query") })
            fail("Denied result")
        } catch (_: SecurityException) { }
        try {
            run(nested = { listing(hit.copy()) })
            fail("Ambiguous identity")
        } catch (_: IOException) { }
        var stopped = false
        try {
            run(cancelled = { stopped },nested = { stopped = true; listing() })
            fail("Cancelled traversal")
        } catch (_: InterruptedIOException) { }
    }
}
