package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class ExplorerCopyUxTest {
    private fun file(id: String) = DirectoryEntry(id, id, "text/plain", 1, null)
    private fun listing(vararg entries: DirectoryEntry) = DirectoryResult.Entries(entries.toList(), true)

    @Test fun onlyOneVisibleSelectedObjectIsReturned() {
        val a = file("a")
        val b = file("b")
        val l = listing(a,b)
        val s = ExplorerSelection()
        s.begin(l)
        assertNull(s.singleVisible(l.entries,l))
        s.toggle(a,l)
        assertSame(a,s.singleVisible(l.entries,l))
        s.toggle(b,l)
        assertNull(s.singleVisible(l.entries,l))
    }

    @Test fun hiddenStaleClonedOrDuplicateItemsCannotBecomeCopySource() {
        val a = file("a")
        val b = file("b")
        val l = listing(a,b)
        val s = ExplorerSelection()
        s.begin(l)
        s.toggle(a,l)
        for (bad in listOf(emptyList(),listOf(b),listOf(a.copy()),listOf(a,a),listOf(a,b.copy()))) {
            assertNull(s.singleVisible(bad,l))
        }
        assertNull(s.singleVisible(l.entries,l.copy()))
        assertSame(a,s.singleVisible(l.entries,l))
    }

    @Test fun endOrRebindInvalidatesSingleSelection() {
        val a = file("a")
        val l = listing(a)
        val s = ExplorerSelection()
        s.begin(l)
        s.toggle(a,l)
        s.end()
        assertNull(s.singleVisible(l.entries,l))
        s.begin(l)
        s.toggle(a,l)
        val fresh = listing(a.copy())
        s.begin(fresh)
        assertNull(s.singleVisible(l.entries,l))
        assertNull(s.singleVisible(fresh.entries,fresh))
    }

    @Test fun selectedFolderAndOversizedFileStillNotEligibleForExport() {
        val folder = DirectoryEntry("d","folder","vnd.android.document/directory",null,null)
        val big = DirectoryEntry("b","big","text/plain",ExportPolicy.MAX_BYTES+1,null)
        for (entry in listOf(folder,big)) {
            val l = listing(entry)
            val s = ExplorerSelection()
            s.begin(l)
            s.toggle(entry,l)
            assertSame(entry,s.singleVisible(l.entries,l))
            assertFalse(ExportPolicy.eligible(entry,l))
        }
    }

    @Test fun exactObservedPeerCanOnlySuggestLocation() {
        val tab = ExplorerTab(2L,"root")
        val o = PaneObservation(tab,listing())
        assertSame(tab,peerPickerHint(1,PanePair(1,2),tab,o))
        assertSame(tab,peerPickerHint(1,PanePair(2,1),tab,o))
    }

    @Test fun wrongPairAndActiveTabNeverSuggestLocation() {
        val tab = ExplorerTab(2L,"root")
        val o = PaneObservation(tab,listing())
        assertNull(peerPickerHint(2,PanePair(1,2),tab,o))
        assertNull(peerPickerHint(3,PanePair(1,2),tab,o))
        assertNull(peerPickerHint(1,null,tab,o))
        assertNull(peerPickerHint(null,PanePair(1,2),tab,o))
    }

    @Test fun changedOrClosedPeerCannotSuggestLocation() {
        val tab = ExplorerTab(2L,"root")
        val o = PaneObservation(tab,listing())
        assertNull(peerPickerHint(1,PanePair(1,2),tab.copy(),o))
        assertNull(peerPickerHint(1,PanePair(1,2),tab.copy(filter="new"),o))
        assertNull(peerPickerHint(1,PanePair(1,2),null,o))
        assertNull(peerPickerHint(1,PanePair(1,2),tab,null))
    }

    @Test fun failedPeerReadCannotSuggestLocation() {
        val tab = ExplorerTab(2L,"root")
        for (failure in ListingFailure.entries) {
            assertNull(peerPickerHint(1,PanePair(1,2),tab,PaneObservation(tab,DirectoryResult.Failure(failure))))
        }
    }
}
