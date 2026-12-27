package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScopedStageTest {
    @get:Rule val temporary = TemporaryFolder()
    private val id = UUID.fromString("11111111-2222-3333-4444-555555555555")
    private fun source() = ByteArrayInputStream("abc".toByteArray())
    private fun expectIo(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        throw AssertionError("Expected IOException")
    }

    @Test fun scopeMustCompleteBeforeVerifiedRecord() {
        val stager = PrivateCopyStager(temporary.newFolder().toPath())
        val receipt = stager.stageScoped(id, 3, 3, { false }) { consume ->
            consume(::source, { false })
            assertEquals(CopyPhase.STAGING, stager.checkpoint(id)?.progress?.phase)
        }
        assertEquals(receipt.evidence, stager.checkpoint(id)?.evidence)
        assertEquals(CopyPhase.VERIFIED, stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun revokedScopeAfterCopyNeverBecomesVerified() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        try {
            stager.stageScoped(id, 3, 3, { false }) { consume ->
                consume(::source, { false })
                throw SecurityException("Revoked")
            }
            fail("Expected SecurityException")
        } catch (_: SecurityException) { }
        assertEquals(CopyPhase.FAILED, stager.checkpoint(id)?.progress?.phase)
        assertNull(stager.checkpoint(id)?.evidence)
        assertArrayEquals("abc".toByteArray(), Files.readAllBytes(root.resolve("$id.stage")))
        expectIo { stager.revalidate(id) }
    }

    @Test fun scopeFailureBeforeOpenCreatesNoStageFile() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        expectIo { stager.stageScoped(id, 3, 3, { false }) { throw IOException("Unavailable") } }
        assertFalse(Files.exists(root.resolve("$id.stage")))
        assertEquals(CopyPhase.FAILED, stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun missingConsumerFailsClosed() {
        val stager = PrivateCopyStager(temporary.newFolder().toPath())
        expectIo { stager.stageScoped(id, 3, 3, { false }) { } }
        assertEquals(CopyPhase.FAILED, stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun repeatedConsumerFailsEvenIfAdapterCatchesError() {
        val stager = PrivateCopyStager(temporary.newFolder().toPath())
        expectIo {
            stager.stageScoped(id, 3, 3, { false }) { consume ->
                consume(::source, { false })
                expectIo { consume({ error("Must not open twice") }, { false }) }
            }
        }
        assertEquals(CopyPhase.FAILED, stager.checkpoint(id)?.progress?.phase)
        assertNull(stager.checkpoint(id)?.evidence)
    }

    @Test fun cancelledAfterScopeReadDoesNotVerify() {
        val stager = PrivateCopyStager(temporary.newFolder().toPath())
        var cancelled = false
        expectIo {
            stager.stageScoped(id, 3, 3, { cancelled }) { consume ->
                consume(::source, { false })
                cancelled = true
            }
        }
        assertEquals(CopyPhase.CANCELLED, stager.checkpoint(id)?.progress?.phase)
        assertNull(stager.checkpoint(id)?.evidence)
    }

    @Test fun declaredSizeMismatchCannotVerify() {
        val stager = PrivateCopyStager(temporary.newFolder().toPath())
        expectIo { stager.stageScoped(id, 4, 4, { false }) { consume -> consume(::source, { false }) } }
        assertEquals(CopyPhase.FAILED, stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun retainedCallbackCannotPerformLateEffect() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        var late: ((() -> InputStream, () -> Boolean) -> Unit)? = null
        expectIo { stager.stageScoped(id, 3, 3, { false }) { late = it } }
        expectIo { requireNotNull(late)({ error("Must not open") }, { false }) }
        assertFalse(Files.exists(root.resolve("$id.stage")))
    }
}
