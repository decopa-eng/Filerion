package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class EntryPropertiesTest {
    private fun row(id: String, name: String = "entry", mime: String? = "text/plain",
                    size: Long? = null, modified: Long? = null) =
        DirectoryEntry(id, name, mime, size, modified)
    private fun list(vararg entries: DirectoryEntry, complete: Boolean = true) =
        DirectoryResult.Entries(entries.toList(), complete)

    @Test fun observedFilePropertiesPreserveExactSizeAndTime() {
        val e = row("a", "report.txt", size = 123, modified = 42)
        assertEquals(EntryProperties("report.txt", EntryKind.FILE, "text/plain", 123, 42),
            EntryProperties.from(e, list(e)))
    }

    @Test fun unobservedOrEqualButForeignSnapshotRejected() {
        val e = row("a")
        assertNull(EntryProperties.from(e, list(e.copy())))
        assertNull(EntryProperties.from(e, list(row("b"))))
    }

    @Test fun sanitizesDisplayFieldsWithoutExposingIdentity() {
        val e = row("secret-provider-id", "a\nb\u202ec", "text/\u202eplain")
        val p = EntryProperties.from(e, list(e))!!
        assertEquals("a\ufffdb\ufffdc", p.name)
        assertEquals("text/\ufffdplain", p.mime)
        assertFalse(p.toString().contains("secret-provider-id"))
    }

    @Test fun foldersAndUnknownTypesDoNotClaimFileSize() {
        val folder = row("d", mime = "vnd.android.document/directory", size = 9, modified = 0)
        val unknown = row("u", mime = null, size = 4)
        assertEquals(EntryKind.FOLDER, EntryProperties.from(folder, list(folder))!!.kind)
        assertNull(EntryProperties.from(folder, list(folder))!!.bytes)
        assertNull(EntryProperties.from(folder, list(folder))!!.modifiedMillis)
        assertEquals(EntryKind.UNKNOWN, EntryProperties.from(unknown, list(unknown))!!.kind)
        assertNull(EntryProperties.from(unknown, list(unknown))!!.bytes)
    }

    @Test fun zeroByteFileNotConfusedWithUnknownSize() {
        val e = row("a", size = 0)
        assertEquals(0L, EntryProperties.from(e, list(e))!!.bytes)
        val other = row("b")
        assertNull(EntryProperties.from(other, list(other))!!.bytes)
    }

    @Test fun summarySeparatesUnknownsAndExcludesFolders() {
        val summary = FolderSummary.from(list(row("a", size = 4), row("b"), row("c", size = 0),
            row("d", mime = "vnd.android.document/directory", size = 99), row("u", mime = null, size = 99)))
        assertEquals(FolderSummary(1, 3, 1, 1, 4, true), summary)
    }

    @Test fun partialListingNeverClaimsCompleteSummary() {
        assertEquals(FolderSummary(0, 1, 0, 0, 7, false),
            FolderSummary.from(list(row("a", size = 7), complete = false)))
    }

    @Test fun sumOverflowIsUnavailableRatherThanWrapped() {
        assertNull(FolderSummary.from(list(row("a", size = Long.MAX_VALUE), row("b", size = 1))).knownFileBytes)
        assertEquals(Long.MAX_VALUE, FolderSummary.from(list(row("a", size = Long.MAX_VALUE),
            row("b", size = 0))).knownFileBytes)
    }

    @Test fun emptyListingIsZeroLoadedMetadata() {
        assertEquals(FolderSummary(0, 0, 0, 0, 0, true), FolderSummary.from(list()))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOversizedSummary() {
        FolderSummary.from(DirectoryResult.Entries(List(513) { row(it.toString()) }, true))
    }
}
