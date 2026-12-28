package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class BoundedEditTest {
    @Test fun rejectedReplacementPreservesSelectedTextAndBlocksUntilAcknowledged() {
        for (limit in listOf(255, DraftReplaceSession.MAX_TERM, TextDraftPolicy.MAX_CHARS)) {
            val guard = BoundedEdit(limit)
            val original = "a".repeat(limit-2)+"😀"
            assertNull(guard.filter(2,original,limit-2,limit))
            assertFalse(guard.rejected)
            assertEquals("😀",guard.filter(3,original,limit-2,limit).toString())
            assertTrue(guard.rejected)
            assertEquals("",guard.filter(Int.MAX_VALUE,original,0,0).toString())
            assertNull(guard.filter(0,original,0,limit))
            assertTrue(guard.rejected)
            guard.acknowledge()
            assertFalse(guard.rejected)
            assertNull(guard.filter(limit,"",0,0))
            assertEquals(original,guard.filter(limit+1,original,0,limit).toString())
            assertTrue(guard.rejected)
        }
    }
}
