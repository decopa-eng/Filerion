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
        assertTrue(history.visible(1,trail,snapshot).isEmpty())
        history.record(1,trail,a,snapshot)
        assertTrue(history.visible(1,trail,listing(a,a.copy())).isEmpty())
        assertTrue(history.visible(1,trail,snapshot).isEmpty())
        history.record(1,trail,a,snapshot)
        val fresh = a.copy()
        assertSame(fresh,history.visible(1,trail,listing(fresh)).single())
        // A complete intervening listing loses the original reference even
        // without opening the history UI; later same-ID rows cannot revive it.
        history.observeListing(1,trail,listing())
        assertTrue(history.visible(1,trail,snapshot).isEmpty())
        history.record(1,trail,a,snapshot)
        history.observeListing(1,trail,listing(a.copy(displayName="changed")))
        assertTrue(history.visible(1,trail,snapshot).isEmpty())
        val unknown = a.copy(sizeBytes=null,modifiedMillis=null)
        history.record(1,trail,unknown,listing(unknown))
        history.observeListing(1,trail,snapshot)
        assertTrue(history.visible(1,trail,listing(unknown)).isEmpty())
        assertTrue(history.visible(1,trail,snapshot).isEmpty())
        history.record(1,trail,a,snapshot)
        history.observeListing(1,trail,DirectoryResult.Failure(ListingFailure.UNAVAILABLE))
        assertTrue(history.visible(1,trail,snapshot).isEmpty())
        // Grant checks apply only to current exact observed history rows.
        // Revocation must be sticky even if a later permission check succeeds.
        val b = file("b")
        val pair = listing(a,b)
        history.record(1,trail,a,pair)
        history.record(1,trail,b,pair)
        val checked = mutableListOf<DirectoryEntry>()
        assertEquals(listOf(b),history.visible(1,trail,pair) {
            checked.add(it)
            it === b
        })
        assertEquals(listOf(b,a),checked)
        assertEquals(listOf(b),history.visible(1,trail,pair) { true })
        assertSame(a,history.visible(2,otherTrail,snapshot).single())
        history.record(1,trail,a,pair)
        assertEquals(listOf(a,b),history.visible(1,trail,pair) { true })
        history.clearTab(1)
        assertSame(a,history.visible(2,otherTrail,snapshot).single())
        history.clearTab(2)
        assertTrue(history.visible(2,otherTrail,snapshot).isEmpty())
    }
}
