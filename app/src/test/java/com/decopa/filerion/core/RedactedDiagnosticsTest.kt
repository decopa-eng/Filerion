package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class RedactedDiagnosticsTest {
    @Test fun typedReportOmitsSensitiveListingFieldsAndNeverInventsVerification() {
        val a = DirectoryResult.Entries(listOf(DirectoryEntry("secret-document","secret-name",
            "application/secret-mime",987654321,123456789)),true,
            TreeListingIdentity("secret-provider","secret-root","secret-root","secret-root"))
        val b = DirectoryResult.Entries(emptyList(),true)
        val diagnostics = RedactedDiagnostics()
        fun preview(result: DirectoryResult?) = diagnostics.preview(RedactedDiagnostics.State(
            RedactedDiagnostics.listing(result),true,false,RedactedDiagnostics.Notice.PRESENT))
        val first = preview(a)
        val second = preview(b)
        assertEquals(first.text,second.text)
        assertFalse(first.text.contains("secret"))
        assertFalse(first.text.contains("987654321"))
        assertFalse(first.text.contains("123456789"))
        assertTrue(first.text.contains("product_acceptance=NOT_ASSESSED"))
        assertTrue(first.text.contains("os_provider_logs=NOT_INSPECTED"))
        assertTrue(first.text.length <= RedactedDiagnostics.MAX_CHARS)
        assertEquals(RedactedDiagnostics.Listing.NOT_OBSERVED,RedactedDiagnostics.listing(null))
        assertEquals(RedactedDiagnostics.Listing.PARTIAL,RedactedDiagnostics.listing(a.copy(complete=false)))
        for (failure in ListingFailure.entries) {
            assertNotEquals(RedactedDiagnostics.Listing.COMPLETE,
                RedactedDiagnostics.listing(DirectoryResult.Failure(failure)))
        }
    }

    @Test fun previewApprovalIsExactOneShotAndClearedOnDismissOrSessionEnd() {
        val diagnostics = RedactedDiagnostics()
        val state = RedactedDiagnostics.State(RedactedDiagnostics.Listing.DENIED,true,false,
            RedactedDiagnostics.Notice.NONE)
        val first = diagnostics.preview(state)
        val second = diagnostics.preview(state)
        assertNull(diagnostics.approve(first))
        assertEquals(second.text,diagnostics.approve(second))
        assertNull(diagnostics.approve(second))
        val abandoned = diagnostics.preview(state)
        diagnostics.clear()
        assertNull(diagnostics.approve(abandoned))
        val fresh = diagnostics.preview(state.copy(screenProtected=false))
        assertTrue(fresh.text.contains("screen_protection=DISABLED"))
        assertNull(diagnostics.approve(abandoned))
        assertEquals(fresh.text,diagnostics.approve(fresh))
    }
}
