package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class RecentPreviewsTest {
    private fun file(id: String) = DirectoryEntry(id,id,"text/plain",3,4)
    private fun listing(vararg rows: DirectoryEntry, complete: Boolean = true) =
        DirectoryResult.Entries(rows.toList(),complete)

    @Test fun disabledByDefaultOptInBoundedMostRecentAndClearedOnSessionEnd() {
        val history = RecentPreviews()
        val trail = FolderTrail.root()
        val rows = List(18) { file("id$it") }
        val snapshot = listing(*rows.toTypedArray())
        history.record(1,trail,rows[0],snapshot)
        assertTrue(history.visible(1,trail,snapshot).isEmpty())
        history.setRecording(true)
        rows.forEach { history.record(1,trail,it,snapshot) }
        assertEquals(rows.takeLast(16).reversed(),history.visible(1,trail,snapshot))
        history.record(1,trail,rows[3],snapshot)
        assertEquals(rows[3],history.visible(1,trail,snapshot).first())
        assertEquals(16,history.visible(1,trail,snapshot).size)
        history.clear()
        assertTrue(history.enabled)
        assertTrue(history.visible(1,trail,snapshot).isEmpty())
        history.record(1,trail,rows[0],snapshot)
        history.endSession()
        assertFalse(history.enabled)
        history.setRecording(true)
        assertTrue(history.visible(1,trail,snapshot).isEmpty())
        history.record(1,trail,rows[0],snapshot)
        history.setRecording(false)
        history.setRecording(true)
        assertTrue(history.visible(1,trail,snapshot).isEmpty())
    }

    @Test fun exactTabTrailAndFreshMetadataOnlyNoPartialOrAmbiguousResolution() {
        val history = RecentPreviews()
        val trail = FolderTrail.root()
        val otherTrail = FolderTrail.root()
        val a = file("a")
        val snapshot = listing(a)
        history.setRecording(true)
        history.record(1,trail,a.copy(),snapshot)
        history.record(1,trail,a,listing(a,complete=false))
        history.record(1,trail,a,listing(a,a.copy()))
        assertTrue(history.visible(1,trail,snapshot).isEmpty())
        history.record(1,trail,a,snapshot)
        history.record(2,otherTrail,a,snapshot)
        assertTrue(history.visible(1,otherTrail,snapshot).isEmpty())
        assertTrue(history.visible(2,trail,snapshot).isEmpty())
        assertTrue(history.visible(1,trail,listing(a,complete=false)).isEmpty())
        assertTrue(history.visible(1,trail,listing(a,a.copy())).isEmpty())
        val fresh = a.copy()
        assertSame(fresh,history.visible(1,trail,listing(fresh)).single())
        assertTrue(history.visible(1,trail,listing(a.copy(displayName="changed"))).isEmpty())
        assertTrue(history.visible(1,trail,snapshot).isEmpty())
        history.clearTab(1)
        assertSame(a,history.visible(2,otherTrail,snapshot).single())
        history.clearTab(2)
        assertTrue(history.visible(2,otherTrail,snapshot).isEmpty())
    }
}
