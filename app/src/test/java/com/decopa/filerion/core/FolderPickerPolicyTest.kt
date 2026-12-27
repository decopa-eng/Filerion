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
    }
}
