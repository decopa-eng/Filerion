package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class AutomationPreviewTest {
    private fun file(id: String, bytes: Long?, mime: String? = "application/octet-stream") =
        DirectoryEntry(id,"file-$id",mime,bytes,null)
    private fun listing(vararg files: DirectoryEntry, complete: Boolean = true) =
        DirectoryResult.Entries(files.toList(),complete)
    private val empty = AutomationPreview.Rule(1,0,0)
    private val copies = AutomationPreview.Rule(1,1,ExportPolicy.MAX_BYTES)

    @Test fun onlyKnownMatchingFilesAppearInReadOnlyReview() {
        val rows=listing(file("1",0),file("2",1),file("3",null),file("4",0,null),
            file("5",0,"vnd.android.document/directory"))
        val preview=AutomationPreview.evaluate(empty,rows) as AutomationPreview.Result.Review
        assertEquals(listOf(AutomationPreview.Match("file-1",0)),preview.matches)
        assertEquals(0L,preview.totalBytes)
        assertEquals(2,preview.uncertain)
        try {
            (preview.matches as MutableList<AutomationPreview.Match>).clear()
            fail("Mutable review")
        } catch (_: UnsupportedOperationException) { }
        val other=AutomationPreview.evaluate(copies,rows) as AutomationPreview.Result.Review
        assertEquals(1L,other.totalBytes)
        assertEquals("file-2",other.matches.single().label)
        val longName = "a".repeat(AutomationPreview.MAX_LABEL_CHARS-2)+"\uD83D\uDE00"+"b".repeat(4096-AutomationPreview.MAX_LABEL_CHARS)
        val bounded = AutomationPreview.evaluate(empty,listing(file("6",0).copy(displayName=longName)))
            as AutomationPreview.Result.Review
        val label = bounded.matches.single().label
        assertTrue(label.length <= AutomationPreview.MAX_LABEL_CHARS)
        assertFalse(label.any { Character.isSurrogate(it) } &&
            label.endsWith("\uD83D…"))
        assertTrue(label.endsWith("…"))
    }

    @Test fun incompleteAmbiguousAndOverBudgetListingsNeverReturnPartialReview() {
        fun blocked(reason: AutomationPreview.Block, rule: AutomationPreview.Rule,
                    rows: DirectoryResult.Entries) =
            assertEquals(AutomationPreview.Result.Blocked(reason),AutomationPreview.evaluate(rule,rows))
        blocked(AutomationPreview.Block.INCOMPLETE,empty,listing(file("1",0),complete=false))
        blocked(AutomationPreview.Block.INVALID_LISTING,empty,listing(file("1",0),file("1",1)))
        blocked(AutomationPreview.Block.INVALID_LISTING,empty,
            listing(*(1..513).map { file(it.toString(),1) }.toTypedArray()))
        blocked(AutomationPreview.Block.QUOTA,empty,
            listing(*(1..33).map { file(it.toString(),0) }.toTypedArray()))
        blocked(AutomationPreview.Block.QUOTA,copies,
            listing(*(1..5).map { file(it.toString(),ExportPolicy.MAX_BYTES) }.toTypedArray()))
        val exact=AutomationPreview.evaluate(copies,
            listing(*(1..4).map { file(it.toString(),ExportPolicy.MAX_BYTES) }.toTypedArray()))
            as AutomationPreview.Result.Review
        assertEquals(AutomationPreview.MAX_TOTAL_BYTES,exact.totalBytes)
        for (args in listOf(Triple(2,0L,1L),Triple(1,-1L,1L),Triple(1,2L,1L),
            Triple(1,0L,ExportPolicy.MAX_BYTES+1))) {
            try { AutomationPreview.Rule(args.first,args.second,args.third); fail("Invalid rule") }
            catch (_: IllegalArgumentException) { }
        }
    }
}
