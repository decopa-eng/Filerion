package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class ExplorerSelectionTest {
    private fun file(id: String) = DirectoryEntry(id, id, "text/plain", 1, null)
    private fun listing(vararg items: DirectoryEntry, complete: Boolean = true) =
        DirectoryResult.Entries(items.toList(), complete)

    @Test fun inactiveSelectionCannotAct() {
        val s = ExplorerSelection()
        val e = file("a")
        val l = listing(e)
        assertFalse(s.active(l))
        assertFalse(s.toggle(e, l))
        assertFalse(s.selectVisible(listOf(e), l))
        assertFalse(s.invertVisible(listOf(e), l))
        assertFalse(s.clear(l))
        assertEquals(0, s.count)
    }

    @Test fun toggleUsesExactObservedObject() {
        val s = ExplorerSelection()
        val e = file("a")
        val l = listing(e)
        assertTrue(s.begin(l))
        assertFalse(s.toggle(e.copy(), l))
        assertTrue(s.toggle(e, l))
        assertTrue(s.contains(e, l))
        assertFalse(s.contains(e.copy(), l))
        assertEquals(1, s.count)
        assertTrue(s.toggle(e, l))
        assertEquals(0, s.count)
    }

    @Test fun equalButDifferentSnapshotCannotChangeSelection() {
        val s = ExplorerSelection()
        val e = file("a")
        val l = listing(e)
        s.begin(l)
        s.toggle(e, l)
        val stale = l.copy()
        assertFalse(s.clear(stale))
        assertFalse(s.toggle(e, stale))
        assertFalse(s.selectVisible(emptyList(), stale))
        assertFalse(s.invertVisible(listOf(e), stale))
        assertTrue(s.contains(e, l))
    }

    @Test fun rebindClearsSameIdAcrossRoots() {
        val s = ExplorerSelection()
        val a = file("same")
        val b = file("same")
        val l = listing(a)
        val other = listing(b)
        s.begin(l)
        s.toggle(a, l)
        s.begin(other)
        assertEquals(0, s.count)
        assertFalse(s.toggle(a, other))
        assertFalse(s.toggle(a, l))
        assertTrue(s.toggle(b, other))
    }

    @Test fun visibleOnlySelectionOnPartialListing() {
        val s = ExplorerSelection()
        val a = file("a")
        val b = file("b")
        val l = listing(a,b,complete=false)
        s.begin(l)
        s.toggle(b,l)
        assertTrue(s.selectVisible(listOf(a),l))
        assertTrue(s.contains(a,l))
        assertFalse(s.contains(b,l))
        assertEquals(1,s.count)
        assertTrue(s.selectRange(b,listOf(a,b),l))
        assertTrue(s.hasRangeAnchor)
        assertFalse(s.invertVisible(l.entries,l))
        assertTrue(s.hasRangeAnchor)
        assertTrue(s.contains(a,l))
        assertTrue(s.contains(b,l))
    }

    @Test fun inverseRemovesHiddenSelection() {
        val s = ExplorerSelection()
        val a = file("a")
        val b = file("b")
        val c = file("c")
        val l = listing(a,b,c)
        s.begin(l)
        s.selectVisible(listOf(a,c),l)
        assertTrue(s.invertVisible(listOf(a,b),l))
        assertEquals(1,s.count)
        assertTrue(s.contains(b,l))
        assertFalse(s.contains(c,l))
    }

    @Test fun invalidVisibleInputIsAtomic() {
        val s = ExplorerSelection()
        val a = file("a")
        val b = file("b")
        val l = listing(a,b)
        s.begin(l)
        s.toggle(a,l)
        for (bad in listOf(listOf(b.copy()),listOf(b,b),listOf(file("foreign")))) {
            assertFalse(s.selectVisible(bad,l))
            assertFalse(s.invertVisible(bad,l))
            assertTrue(s.contains(a,l))
            assertEquals(1,s.count)
        }
    }

    @Test fun duplicateOrOversizedSnapshotFailsClosed() {
        val s = ExplorerSelection()
        val a = file("a")
        val l = listing(a)
        s.begin(l)
        s.toggle(a,l)
        assertFalse(s.begin(listing(a,a.copy())))
        assertFalse(s.active(l))
        assertEquals(0,s.count)
        assertFalse(s.begin(DirectoryResult.Entries(List(513) { file("id$it") },true)))
        assertEquals(0,s.count)
    }

    @Test fun fullBoundSelectionAndInverse() {
        val s = ExplorerSelection()
        val l = DirectoryResult.Entries(List(512) { file("id$it") },true)
        assertTrue(s.begin(l))
        assertTrue(s.selectVisible(l.entries,l))
        assertEquals(512,s.count)
        val inspected = requireNotNull(s.inspectVisible(l.entries,l))
        assertEquals(s.summarizeVisible(l.entries,l),inspected.summary)
        assertEquals(512,inspected.chosen.size)
        l.entries.zip(inspected.chosen).forEach { (a,b) -> assertSame(a,b) }
        assertFalse(inspected.extensionMatch)
        assertFalse(inspected.mimeMatch)
        assertNull(s.inspectVisible(l.entries.drop(1),l))
        assertNull(s.inspectVisible(l.entries,l.copy()))
        assertNull(s.inspectVisible(l.entries.map { it.copy() },l))
        assertNull(s.inspectVisible(l.entries.dropLast(1)+l.entries.first(),l))
        assertTrue(s.invertVisible(l.entries,l))
        assertEquals(0,s.count)
    }

    @Test fun filterClearAndEndInvalidatePreviousActions() {
        val s = ExplorerSelection()
        val e = file("a")
        val l = listing(e)
        s.begin(l)
        s.toggle(e,l)
        assertTrue(s.clear(l))
        assertTrue(s.active(l))
        assertEquals(0,s.count)
        s.end()
        assertFalse(s.toggle(e,l))
        assertFalse(s.active(l))
    }

    @Test fun selectionSummaryIsExactVisibleOnlyAndNeverRecursive() {
        val s=ExplorerSelection()
        val huge=file("huge").copy(sizeBytes=Long.MAX_VALUE)
        val another=file("another").copy(sizeBytes=Long.MAX_VALUE)
        val missing=file("missing").copy(sizeBytes=null)
        val zero=file("zero").copy(sizeBytes=0)
        val folder=DirectoryEntry("folder","folder","vnd.android.document/directory",999,null)
        val unknown=file("unknown").copy(mimeType=null,sizeBytes=777)
        val invalid=file("invalid").copy(mimeType="invalid mime",sizeBytes=888)
        val l=listing(huge,another,missing,zero,folder,unknown,invalid,complete=false)
        assertNull(s.summarizeVisible(l.entries,l))
        assertTrue(s.begin(l))
        assertEquals(SelectionSummary(0,0,0,0,0,java.math.BigInteger.ZERO),
            s.summarizeVisible(l.entries,l))
        assertTrue(s.selectVisible(l.entries,l))
        val total=java.math.BigInteger.valueOf(Long.MAX_VALUE).multiply(java.math.BigInteger.TWO)
        assertEquals(SelectionSummary(7,1,4,2,1,total),s.summarizeVisible(l.entries,l))
        assertNull(s.summarizeVisible(l.entries.drop(1),l))
        assertNull(s.summarizeVisible(l.entries.map { it.copy() },l))
        assertNull(s.summarizeVisible(l.entries,l.copy()))
        assertTrue(s.toggle(huge,l))
        assertEquals(java.math.BigInteger.valueOf(Long.MAX_VALUE),
            s.summarizeVisible(l.entries,l)?.knownFileBytes)
        assertTrue(s.clear(l))
        assertEquals(0,s.summarizeVisible(l.entries,l)?.count)
    }

    @Test fun rangeSelectsOnlyVisibleItemsInEitherDirection() {
        val s = ExplorerSelection()
        val a=file("a"); val b=file("b"); val c=file("c"); val d=file("d")
        val l=listing(a,b,c,d,complete=false)
        val visible=listOf(d,b,a)
        assertTrue(s.begin(l))
        assertTrue(s.selectRange(a,visible,l))
        assertTrue(s.hasRangeAnchor)
        assertTrue(s.selectRange(d,visible,l))
        assertFalse(s.hasRangeAnchor)
        assertEquals(visible,s.selectedVisible(visible,l))
        assertFalse(s.contains(c,l))
        assertTrue(s.clear(l))
        assertTrue(s.selectRange(d,visible,l))
        assertTrue(s.selectRange(b,visible,l))
        assertEquals(listOf(d,b),s.selectedVisible(visible,l))
    }

    @Test fun rangeRejectsClonedHiddenDuplicateAndStaleInputs() {
        val s=ExplorerSelection()
        val a=file("a"); val b=file("b"); val c=file("c")
        val l=listing(a,b,c)
        val visible=listOf(a,b)
        assertFalse(s.selectRange(a,visible,l))
        assertTrue(s.begin(l))
        assertTrue(s.selectRange(a,visible,l))
        assertFalse(s.selectRange(b.copy(),visible,l))
        assertFalse(s.selectRange(c,visible,l))
        assertFalse(s.selectRange(b,listOf(a,b,b),l))
        assertFalse(s.selectRange(b,visible,l.copy()))
        assertEquals(1,s.count)
        assertTrue(s.hasRangeAnchor)
        assertTrue(s.selectRange(b,visible,l))
        assertEquals(visible,s.selectedVisible(visible,l))
    }

    @Test fun rangeOrderChangesAndExplicitResetNeverUseOldAnchor() {
        val s=ExplorerSelection()
        val a=file("a"); val b=file("b"); val c=file("c")
        val l=listing(a,b,c)
        assertTrue(s.begin(l))
        assertTrue(s.selectRange(a,l.entries,l))
        assertFalse(s.selectRange(c,l.entries.reversed(),l))
        assertFalse(s.hasRangeAnchor)
        assertEquals(1,s.count)
        assertTrue(s.selectRange(c,l.entries.reversed(),l))
        s.resetRange(l)
        assertFalse(s.hasRangeAnchor)
        assertTrue(s.selectRange(b,l.entries,l))
        assertTrue(s.hasRangeAnchor)
        assertTrue(s.clear(l))
        assertFalse(s.hasRangeAnchor)
        assertEquals(0,s.count)
    }

    @Test fun rangeAnchorClearsOnOtherSelectionActionsAndRebind() {
        val s=ExplorerSelection()
        val a=file("a"); val b=file("b"); val l=listing(a,b)
        assertTrue(s.begin(l))
        assertTrue(s.selectRange(a,l.entries,l))
        assertTrue(s.toggle(b,l))
        assertFalse(s.hasRangeAnchor)
        assertTrue(s.selectRange(a,l.entries,l))
        assertTrue(s.selectVisible(l.entries,l))
        assertFalse(s.hasRangeAnchor)
        assertTrue(s.selectRange(b,l.entries,l))
        assertTrue(s.invertVisible(l.entries,l))
        assertFalse(s.hasRangeAnchor)
        assertTrue(s.selectRange(a,l.entries,l))
        assertTrue(s.begin(listing(a.copy(),b.copy())))
        assertFalse(s.hasRangeAnchor)
        assertEquals(0,s.count)
        assertFalse(s.selectRange(b,l.entries,l))
    }

    @Test fun changedVisibleSubsetInvalidatesHiddenRangeAnchor() {
        val s=ExplorerSelection()
        val a=file("a"); val b=file("b"); val c=file("c")
        val l=listing(a,b,c)
        assertTrue(s.begin(l))
        assertTrue(s.selectRange(a,l.entries,l))
        assertFalse(s.selectRange(b,listOf(b,c),l))
        assertFalse(s.hasRangeAnchor)
        assertEquals(1,s.count)
        assertTrue(s.contains(a,l))
        assertFalse(s.contains(b,l))
    }

    @Test fun extensionMatchUsesFinalRawSuffixNotMimeAndOnlyVisibleFiles() {
        val s=ExplorerSelection()
        val a=file("a").copy(displayName="report.TXT")
        val b=file("b").copy(displayName="backup.tar.txt",mimeType="application/octet-stream")
        val hidden=file("hidden").copy(displayName="hidden.txt")
        val dot=file("dot").copy(displayName=".txt")
        val folder=file("folder").copy(displayName="folder.txt",mimeType="vnd.android.document/directory")
        val unknown=file("unknown").copy(displayName="unknown.txt",mimeType=null)
        val other=file("other").copy(displayName="report.txt.bak")
        val l=listing(a,b,hidden,dot,folder,unknown,other,complete=false)
        val visible=listOf(a,b,dot,folder,unknown,other)
        assertTrue(s.begin(l))
        assertTrue(s.toggle(a,l))
        assertTrue(s.canSelectMatching(SelectionMatch.EXTENSION,visible,l))
        val inspected = requireNotNull(s.inspectVisible(visible,l))
        assertSame(a,inspected.chosen.single())
        assertEquals(s.summarizeVisible(visible,l),inspected.summary)
        assertTrue(inspected.extensionMatch)
        assertTrue(inspected.mimeMatch)
        assertTrue(s.selectMatching(SelectionMatch.EXTENSION,visible,l))
        assertEquals(listOf(a,b),s.selectedVisible(visible,l))
        assertFalse(s.contains(hidden,l))
        assertFalse(s.canSelectMatching(SelectionMatch.EXTENSION,visible,l))
    }

    @Test fun mimeMatchIsExactCaseInsensitiveAndIndependentOfSuffix() {
        val s=ExplorerSelection()
        val a=file("a").copy(displayName="a.txt",mimeType="text/plain")
        val b=file("b").copy(displayName="b.log",mimeType="TEXT/PLAIN")
        val c=file("c").copy(displayName="c.txt",mimeType="text/html")
        val d=file("d").copy(displayName="d.txt",mimeType="text/plain; charset=utf-8")
        val l=listing(a,b,c,d)
        assertTrue(s.begin(l))
        assertTrue(s.toggle(a,l))
        assertTrue(s.selectMatching(SelectionMatch.MIME,l.entries,l))
        assertEquals(listOf(a,b),s.selectedVisible(l.entries,l))
    }

    @Test fun matchingRejectsStaleScopeAndUnsupportedSuffixWithoutChangingSelection() {
        val s=ExplorerSelection()
        val a=file("a").copy(displayName="report.txt")
        val b=file("b").copy(displayName="copy.txt")
        val l=listing(a,b)
        assertTrue(s.begin(l))
        assertTrue(s.selectRange(a,l.entries,l))
        assertFalse(s.selectMatching(SelectionMatch.EXTENSION,listOf(a.copy(),b),l))
        assertFalse(s.selectMatching(SelectionMatch.MIME,listOf(a,b,b),l))
        assertFalse(s.selectMatching(SelectionMatch.MIME,listOf(b),l))
        assertFalse(s.selectMatching(SelectionMatch.MIME,l.entries,l.copy()))
        assertEquals(1,s.count)
        assertTrue(s.hasRangeAnchor)
        assertTrue(s.selectMatching(SelectionMatch.MIME,l.entries,l))
        assertFalse(s.hasRangeAnchor)
        assertEquals(2,s.count)
        for (name in listOf("plain",".txt","name.","name.é","name."+"a".repeat(33))) {
            val entry=file("bad").copy(displayName=name)
            val current=listing(entry)
            assertTrue(s.begin(current))
            assertTrue(s.toggle(entry,current))
            assertFalse(s.canSelectMatching(SelectionMatch.EXTENSION,current.entries,current))
            assertFalse(s.selectMatching(SelectionMatch.EXTENSION,current.entries,current))
            assertEquals(1,s.count)
        }
    }
}
