package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class ExportFlowTest {
    private fun entry(name: String = "file.txt", mime: String? = "text/plain", bytes: Long? = 3) =
        DirectoryEntry("id", name, mime, bytes, null)
    private fun eligible(e: DirectoryEntry) = ExportPolicy.eligible(e, DirectoryResult.Entries(listOf(e), true))

    @Test fun exactObservedSourceAndPortableNameRequired() {
        val e = entry()
        assertTrue(eligible(e))
        assertFalse(ExportPolicy.eligible(e.copy(), DirectoryResult.Entries(listOf(e), true)))
        val others = List(DirectoryListing.MAX_ENTRIES-1) { e.copy(documentId="other"+it) }
        assertTrue(ExportPolicy.eligible(e,DirectoryResult.Entries(others+e,false)))
        for (rows in listOf(listOf(e,e),listOf(e.copy(),e),listOf(e,e.copy(displayName="alias")),
            others+e+e.copy(documentId="extra"))) {
            assertFalse(ExportPolicy.eligible(e,DirectoryResult.Entries(rows,false)))
        }
        assertFalse(eligible(entry(name = "../file")))
    }
    @Test fun concreteMimeRequired() {
        for (mime in listOf(null, "*/*", "text/*", "text/plain; charset=utf-8", "vnd.android.document/directory", "VND.ANDROID.DOCUMENT/DIRECTORY")) {
            assertFalse(eligible(entry(mime = mime)))
        }
        assertTrue(eligible(entry(mime = "application/octet-stream")))
    }
    @Test fun sizeCeilingAndUnknownSize() {
        assertTrue(eligible(entry(bytes = 0)))
        assertTrue(eligible(entry(bytes = null)))
        assertTrue(eligible(entry(bytes = ExportPolicy.MAX_BYTES)))
        assertFalse(eligible(entry(bytes = ExportPolicy.MAX_BYTES + 1)))
    }
    @Test fun unsolicitedAndDuplicateResultsIgnored() {
        val session = ExportPickerSession<String, String>()
        assertFalse(session.receive("target"))
        assertNull(session.take())
        assertTrue(session.begin("source"))
        assertTrue(session.receive("target"))
        assertFalse(session.receive("other"))
        assertEquals("source" to "target", session.take())
        assertNull(session.take())
    }
    @Test fun secondPickerCannotReplacePendingOrReadySession() {
        val session = ExportPickerSession<String, String>()
        assertTrue(session.begin("first"))
        assertFalse(session.begin("second"))
        assertTrue(session.receive("target"))
        assertFalse(session.begin("third"))
        assertEquals("first" to "target", session.take())
        assertFalse(session.busy)
        assertTrue(session.begin("next"))
    }
    @Test fun cancellationConsumesPendingWithoutTarget() {
        val session = ExportPickerSession<String, String>()
        session.begin("source")
        assertTrue(session.receive(null))
        assertFalse(session.busy)
        assertNull(session.take())
        assertFalse(session.receive("late"))
    }
    @Test fun destructionInvalidatesPendingAndReady() {
        val session = ExportPickerSession<String, String>()
        session.begin("source")
        session.clear()
        assertFalse(session.receive("late"))
        session.begin("other")
        session.receive("target")
        session.clear()
        assertNull(session.take())
    }
    @Test fun resultCanWaitForResumeWithoutSecondConsumption() {
        val session = ExportPickerSession<String, String>()
        session.begin("source")
        session.receive("target")
        assertTrue(session.busy)
        assertEquals("source" to "target", session.take())
        assertNull(session.take())
        assertFalse(session.busy)
    }
}
