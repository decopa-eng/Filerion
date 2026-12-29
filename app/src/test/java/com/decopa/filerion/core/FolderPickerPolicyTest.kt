package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class FolderPickerPolicyTest {
    @Test fun cancelledResultCannotReplaceCurrentRootOrInvokeValidation() {
        assertEquals(FolderSelection.Cancelled,
            FolderPickerPolicy.resolve(false, "unexpected", true) { error("Must not validate") })
    }

    @Test fun absentCandidateOrGrantIsDeniedWithoutValidation() {
        assertEquals(FolderSelection.Denied,
            FolderPickerPolicy.resolve<String>(true, null, true) { error("Must not validate") })
        assertEquals(FolderSelection.Denied,
            FolderPickerPolicy.resolve(true, "candidate", false) { error("Must not validate") })
    }

    @Test fun invalidOrRevokedTreeCannotReplaceCurrentRoot() {
        assertEquals(FolderSelection.Denied,
            FolderPickerPolicy.resolve(true, "candidate", true) { false })
    }

    @Test fun validResultPreservesExactOpaqueObject() {
        val candidate = Any()
        val result = FolderPickerPolicy.resolve(true, candidate, true) { it === candidate }
        assertSame(candidate, (result as FolderSelection.Selected).root)
        // Shared shape policy: no clip fallback, no multi-item selection,
        // no mismatched or non-URI clip, and retain the exact data object.
        assertSame(candidate, SinglePickerResult.resolve(candidate,null) { error("No clip") })
        assertSame(candidate, SinglePickerResult.resolve(candidate,1) { candidate })
        assertNull(SinglePickerResult.resolve<Any>(null,1) { error("No data") })
        for (count in listOf(0,2,Int.MAX_VALUE))
            assertNull(SinglePickerResult.resolve(candidate,count) { error("Invalid clip count") })
        assertNull(SinglePickerResult.resolve(candidate,1) { null })
        assertNull(SinglePickerResult.resolve(candidate,1) { Any() })
    }
}
