package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class ScopedCopyIntentTest {
    @Test fun bindsExactRowAndObservedBytesAcrossTabChanges() {
        val row = DirectoryEntry("source","a.txt","text/plain",3,null)
        val listing = DirectoryResult.Entries(listOf(row),true)
        val tabs = ExplorerTabs<String>()
        assertTrue(tabs.open("root"))
        val source = requireNotNull(tabs.active)
        val evidence = StagedCopyEvidence(3,"a".repeat(64))
        val copied = requireNotNull(ScopedCopyIntent.create(source,listing,row,evidence))
        assertSame(row,copied.entry)
        assertSame(listing,copied.snapshot)
        assertEquals(evidence,copied.evidence)
        assertTrue(tabs.open("destination"))
        assertTrue(copied.sourceOpen(tabs.tabs))
        assertTrue(tabs.switch(source.id))
        assertTrue(tabs.replaceRoot("root"))
        assertFalse(copied.sourceOpen(tabs.tabs))
        assertNull(ScopedCopyIntent.create(source,listing,row.copy(),evidence))
        assertNull(ScopedCopyIntent.create(source,listing,row,StagedCopyEvidence(4,"b".repeat(64))))
        val unknown = row.copy(sizeBytes=null)
        assertNull(ScopedCopyIntent.create(source,DirectoryResult.Entries(listOf(unknown),true),
            unknown,StagedCopyEvidence(ExportPolicy.MAX_BYTES+1,"a".repeat(64))))
    }
}
