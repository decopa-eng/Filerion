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
        val l = DirectoryResult.Entries(List(512) { file("id$it") },false)
        assertTrue(s.begin(l))
        assertTrue(s.selectVisible(l.entries,l))
        assertEquals(512,s.count)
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
}
