package com.decopa.filerion.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CopyProgressTest {
    @Test fun validSequence() {
        var state = CopyProgress()
        for (event in listOf(CopyEvent.START, CopyEvent.VERIFY, CopyEvent.BEGIN_PUBLISH, CopyEvent.CONFIRM)) {
            state = requireNotNull(state.advance(event))
        }
        assertEquals(CopyPhase.COMMITTED, state.phase)
    }

    @Test fun unverifiedPublishDenied() {
        assertNull(CopyProgress(CopyPhase.STAGING).advance(CopyEvent.BEGIN_PUBLISH))
    }

    @Test fun prematureConfirmationDenied() {
        assertNull(CopyProgress(CopyPhase.VERIFIED).advance(CopyEvent.CONFIRM))
    }

    @Test fun cancellationBeforePublish() {
        assertEquals(CopyPhase.CANCELLED, CopyProgress(CopyPhase.STAGING).advance(CopyEvent.CANCEL)?.phase)
    }

    @Test fun cancellationDuringPublishIsUnresolved() {
        assertEquals(CopyPhase.UNRESOLVED, CopyProgress(CopyPhase.PUBLISHING).advance(CopyEvent.CANCEL)?.phase)
    }

    @Test fun interruptedPublishIsUnresolved() {
        assertEquals(CopyPhase.UNRESOLVED, CopyProgress(CopyPhase.PUBLISHING).advance(CopyEvent.INTERRUPTED)?.phase)
    }

    @Test fun failedPublishIsUnresolved() {
        assertEquals(CopyPhase.UNRESOLVED, CopyProgress(CopyPhase.PUBLISHING).advance(CopyEvent.FAIL)?.phase)
    }

    @Test fun terminalStatesCannotReplay() {
        for (phase in listOf(CopyPhase.COMMITTED, CopyPhase.CANCELLED, CopyPhase.FAILED, CopyPhase.UNRESOLVED)) {
            for (event in CopyEvent.entries) assertNull(CopyProgress(phase).advance(event))
        }
    }
}
