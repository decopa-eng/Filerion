package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class ExternalViewPolicyTest {
    private fun entry(mime: String?, name: String = "file") =
        DirectoryEntry("opaque", name, mime, null, null)
    private fun eligible(e: DirectoryEntry) =
        ExternalViewPolicy.eligible(e, DirectoryResult.Entries(listOf(e), true))

    @Test fun knownDocumentMediaAndOfficeTypesAccepted() {
        for (mime in listOf("application/pdf", "text/plain", "image/jpeg", "audio/flac",
            "video/x-matroska", "application/vnd.openxmlformats-officedocument.wordprocessingml.document")) {
            assertTrue(eligible(entry(mime)))
        }
    }

    @Test fun noUnknownWildcardOrGenericBinaryGrant() {
        for (mime in listOf(null, "*/*", "image/*", "application/octet-stream")) {
            assertFalse(eligible(entry(mime)))
        }
    }

    @Test fun executableAndActiveWebMimeNotAdmitted() {
        for (mime in listOf("application/vnd.android.package-archive", "application/x-executable",
            "text/html", "application/javascript", "image/svg+xml", "application/x-msdownload")) {
            assertFalse(eligible(entry(mime)))
        }
    }

    @Test fun folderAndArchivesNotAdmitted() {
        for (mime in listOf("vnd.android.document/directory", "application/zip", "application/x-rar-compressed")) {
            assertFalse(eligible(entry(mime)))
        }
    }

    @Test fun filenameDoesNotDetermineMimeOrAuthority() {
        assertFalse(eligible(entry(null, "photo.jpg")))
        assertFalse(eligible(entry("application/octet-stream", "report.pdf")))
        assertTrue(eligible(entry("application/pdf", "opaque-name")))
    }

    @Test fun staleEqualButForeignObjectRejected() {
        val e = entry("application/pdf")
        assertFalse(ExternalViewPolicy.eligible(e.copy(), DirectoryResult.Entries(listOf(e), true)))
    }

    @Test fun partialSnapshotAllowsOnlyActualObservedEntry() {
        val e = entry("application/pdf")
        val snapshot = DirectoryResult.Entries(listOf(e), false)
        assertTrue(ExternalViewPolicy.eligible(e, snapshot))
        assertFalse(ExternalViewPolicy.eligible(e.copy(documentId = "other"), snapshot))
        assertFalse(ExternalViewPolicy.eligible(e,snapshot.copy(entries=listOf(e,e))))
        assertFalse(ExternalViewPolicy.eligible(e,snapshot.copy(entries=listOf(e.copy(displayName="alias"),e))))
        val others = List(DirectoryListing.MAX_ENTRIES-1) { e.copy(documentId="other-$it") }
        assertTrue(ExternalViewPolicy.eligible(e,snapshot.copy(entries=others+e)))
        assertFalse(ExternalViewPolicy.eligible(e,snapshot.copy(entries=others+e+e.copy(documentId="extra"))))
    }

    @Test fun noncanonicalMimeIsNotSilentlyExpanded() {
        for (mime in listOf("IMAGE/JPEG", "image/jpeg; charset=utf-8", " image/jpeg")) {
            assertFalse(eligible(entry(mime)))
        }
    }
}
