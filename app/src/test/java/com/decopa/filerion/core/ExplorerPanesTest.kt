package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class ExplorerPanesTest {
    private val ids = listOf(1L,2L,3L)
    @Test fun disabledDoesNotAllocatePair() {
        val p = ExplorerPanes()
        assertNull(p.reconcile(1,ids))
        assertFalse(p.enabled)
    }
    @Test fun requiresTwoDistinctLiveTabs() {
        for (invalid in listOf(emptyList(),listOf(1L),listOf(1L,1L),listOf(2L,3L))) {
            val p = ExplorerPanes()
            assertFalse(p.setEnabled(true,1,invalid))
            assertFalse(p.enabled)
        }
    }
    @Test fun activatesTwoExistingTabsAndStableSlots() {
        val p = ExplorerPanes()
        assertTrue(p.setEnabled(true,2,ids))
        val pair = p.reconcile(2,ids)
        assertEquals(PanePair(2,1),pair)
        assertEquals(pair,p.reconcile(1,ids))
        assertEquals(pair,p.reconcile(2,ids))
        assertEquals(1L,pair?.other(2))
        assertNull(pair?.other(3))
    }
    @Test fun thirdTabReplacesOnlyPreviouslyActiveSlot() {
        val p = ExplorerPanes()
        p.setEnabled(true,1,ids)
        p.reconcile(2,ids)
        assertEquals(PanePair(1,3),p.reconcile(3,ids))
        p.reconcile(1,ids)
        assertEquals(PanePair(2,3),p.reconcile(2,ids))
    }
    @Test fun closedPeerReplacedByLiveTab() {
        val p = ExplorerPanes()
        p.setEnabled(true,1,ids)
        assertEquals(PanePair(1,3),p.reconcile(1,listOf(1L,3L)))
    }
    @Test fun closeActiveUsesRemainingTabAndMaintainsSlot() {
        val p = ExplorerPanes()
        p.setEnabled(true,1,ids)
        assertEquals(PanePair(3,2),p.reconcile(2,listOf(2L,3L)))
    }
    @Test fun collapseAtOneTabDoesNotAutomaticallyReopen() {
        val p = ExplorerPanes()
        p.setEnabled(true,1,ids)
        assertNull(p.reconcile(1,listOf(1L)))
        assertFalse(p.enabled)
        assertNull(p.reconcile(1,ids))
    }
    @Test fun disableResetsOldPair() {
        val p = ExplorerPanes()
        p.setEnabled(true,1,ids)
        assertFalse(p.setEnabled(false,1,ids))
        assertTrue(p.setEnabled(true,3,ids))
        assertEquals(PanePair(3,1),p.reconcile(3,ids))
    }
    @Test fun observationRejectsChangedContextEvenWithSameRootAndId() {
        val t = ExplorerTabs<String>()
        t.open("same")
        val first = t.active!!
        val read = PaneObservation(first,DirectoryResult.Entries(emptyList(),true))
        assertTrue(read.matches(first))
        assertFalse(read.matches(first.copy()))
        t.setFilter("changed")
        assertFalse(read.matches(t.active))
        t.open("same")
        assertFalse(read.matches(t.active))
        assertFalse(read.matches(null))
    }
    @Test fun responsiveBoundary() {
        assertFalse(ExplorerPanes.sideBySide(0))
        assertFalse(ExplorerPanes.sideBySide(599))
        assertTrue(ExplorerPanes.sideBySide(600))
        assertTrue(ExplorerPanes.sideBySide(1200))
    }
}
