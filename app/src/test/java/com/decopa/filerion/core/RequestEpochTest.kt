package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class RequestEpochTest {
    @Test fun newRequestInvalidatesOldResult() {
        val epoch = RequestEpoch()
        val first = epoch.begin()
        val second = epoch.begin()
        assertFalse(epoch.isCurrent(first))
        assertTrue(epoch.isCurrent(second))
    }
    @Test fun closingFolderInvalidatesPendingResult() {
        val epoch = RequestEpoch()
        val token = epoch.begin()
        epoch.invalidate()
        assertFalse(epoch.isCurrent(token))
    }
    @Test fun replacementAfterInvalidationIsDistinct() {
        val epoch = RequestEpoch()
        val token = epoch.begin()
        epoch.invalidate()
        val next = epoch.begin()
        assertFalse(epoch.isCurrent(token))
        assertTrue(epoch.isCurrent(next))
    }
    @Test fun displayLabelPreservesOrdinaryUnicode() {
        assertEquals("İstanbul 文件 العربية.txt", DisplayLabel.safe("İstanbul 文件 العربية.txt"))
    }
    @Test fun displayLabelNeutralizesControlAndBidiOverrides() {
        assertEquals("a\ufffdb\ufffdc\ufffdd", DisplayLabel.safe("a\nb\u202ec\u2066d"))
    }
    @Test fun displaySanitizationDoesNotAlterProviderIdentity() {
        val entry = DirectoryEntry("opaque-id", "file\nname", null, null, null)
        assertEquals("file\ufffdname", DisplayLabel.safe(entry.displayName))
        assertEquals("file\nname", entry.displayName)
        assertEquals("opaque-id", entry.documentId)
    }
}
