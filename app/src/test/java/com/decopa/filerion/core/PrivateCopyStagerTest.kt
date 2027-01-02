package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrivateCopyStagerTest {
    @get:Rule val temporary = TemporaryFolder()
    private val id = UUID.fromString("11111111-2222-3333-4444-555555555555")
    private fun input() = ByteArrayInputStream("abc".toByteArray())
    private fun expectIo(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        throw AssertionError("Expected IOException")
    }

    @Test fun stagesRealPrivateFileAndRecordsVerification() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::input, 3, 3)
        assertEquals(id, receipt.operationId)
        assertEquals(3L, receipt.evidence.bytes)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", receipt.evidence.sha256)
        assertArrayEquals("abc".toByteArray(), Files.readAllBytes(root.resolve("$id.stage")))
        assertEquals(CopyCheckpoint(id, 2, CopyProgress(CopyPhase.VERIFIED), receipt.evidence), stager.checkpoint(id))
    }

    @Test fun duplicateOperationCannotReopenSourceOrOverwrite() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        stager.stage(id, ::input, 3)
        expectIo { stager.stage(id, { error("Must not open") }, 3) }
        assertArrayEquals("abc".toByteArray(), Files.readAllBytes(root.resolve("$id.stage")))
        assertEquals(CopyPhase.VERIFIED, stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun existingStageWithoutJournalIsPreserved() {
        val root = temporary.newFolder().toPath()
        val path = root.resolve("$id.stage")
        Files.write(path, byteArrayOf(9))
        val stager = PrivateCopyStager(root)
        expectIo { stager.stage(id, { error("Must not open") }, 3) }
        assertNull(stager.checkpoint(id))
        assertArrayEquals(byteArrayOf(9), Files.readAllBytes(path))
    }

    @Test fun existingSymlinkIsNeverFollowed() {
        val root = temporary.newFolder().toPath()
        val other = Files.write(root.resolve("other"), byteArrayOf(7))
        Files.createSymbolicLink(root.resolve("$id.stage"), other)
        val stager = PrivateCopyStager(root)
        expectIo { stager.stage(id, { error("Must not open") }, 3) }
        assertNull(stager.checkpoint(id))
        assertArrayEquals(byteArrayOf(7), Files.readAllBytes(other))
    }

    @Test fun cancellationRecordsTerminalStateWithoutCreatingStage() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        expectIo { stager.stage(id, { error("Must not open") }, 3, cancelled = { true }) }
        assertEquals(CopyPhase.CANCELLED, stager.checkpoint(id)?.progress?.phase)
        assertFalse(Files.exists(root.resolve("$id.stage")))
    }

    @Test fun sourceOpenFailureRecordedAndNeverRetried() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        expectIo { stager.stage(id, { throw IOException("source unavailable") }, 3) }
        assertEquals(CopyPhase.FAILED, stager.checkpoint(id)?.progress?.phase)
        assertFalse(Files.exists(root.resolve("$id.stage")))
        expectIo { stager.stage(id, { error("Must not reopen") }, 3) }
    }

    @Test fun oversizedDeclarationDoesNotStartOperation() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        expectIo { stager.stage(id, { error("Must not open") }, 2, 3) }
        assertNull(stager.checkpoint(id))
        assertFalse(Files.exists(root.resolve("$id.stage")))
    }

    @Test fun overBudgetPartialStageRetainedAndNotVerified() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        expectIo { stager.stage(id, ::input, 2) }
        assertEquals(CopyPhase.FAILED, stager.checkpoint(id)?.progress?.phase)
        assertTrue(Files.size(root.resolve("$id.stage")) <= 2)
    }

    @Test fun sameLengthCorruptionOnReadbackIsRejected() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val corruptingSource = object : ByteArrayInputStream("abc".toByteArray()) {
            override fun close() {
                Files.write(root.resolve("$id.stage"), "abd".toByteArray(), StandardOpenOption.WRITE)
                super.close()
            }
        }
        expectIo { stager.stage(id, { corruptingSource }, 3) }
        assertEquals(CopyPhase.FAILED, stager.checkpoint(id)?.progress?.phase)
        assertArrayEquals("abd".toByteArray(), Files.readAllBytes(root.resolve("$id.stage")))

        // A different local object with identical bytes must not replace the
        // file being observed through the already-open descriptor.
        val otherId = UUID.randomUUID()
        val receipt = stager.stage(otherId,::input,3)
        val stage = root.resolve("$otherId.stage")
        val original = root.resolve("retained-original")
        val replacement = Files.write(root.resolve("replacement"),"abc".toByteArray())
        var checks = 0
        expectIo {
            stager.revalidate(otherId) {
                if (++checks == 3) {
                    Files.move(stage,original)
                    Files.move(replacement,stage)
                }
                false
            }
        }
        assertTrue(Files.exists(original))
        assertFalse(Files.isSameFile(original,stage))
        assertArrayEquals("abc".toByteArray(),Files.readAllBytes(stage))
        assertEquals(receipt.evidence,stager.checkpoint(otherId)?.evidence)
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(otherId)?.progress?.phase)
    }

    @Test fun restartedVerifiedStageCannotAuthorizeFurtherEffects() {
        val root = temporary.newFolder().toPath()
        PrivateCopyStager(root).stage(id, ::input, 3)
        val reopened = PrivateCopyStager(root)
        val recovered = reopened.recoverInterrupted(id)
        assertEquals(CopyPhase.FAILED, recovered?.progress?.phase)
        assertEquals(recovered, reopened.recoverInterrupted(id))
        assertArrayEquals("abc".toByteArray(), Files.readAllBytes(root.resolve("$id.stage")))
    }

    @Test fun interruptedStagingPreservesPartialData() {
        val root = temporary.newFolder().toPath()
        val store = CopyCheckpointStore(root)
        store.begin(id)
        store.advance(id, 0, CopyEvent.START)
        Files.write(root.resolve("$id.stage"), byteArrayOf(1))
        val reopened = PrivateCopyStager(root)
        assertEquals(CopyPhase.FAILED, reopened.recoverInterrupted(id)?.progress?.phase)
        assertArrayEquals(byteArrayOf(1), Files.readAllBytes(root.resolve("$id.stage")))
    }

    @Test fun uncertainPublicationNeverReplayed() {
        val root = temporary.newFolder().toPath()
        val store = CopyCheckpointStore(root)
        store.begin(id)
        store.advance(id, 0, CopyEvent.START)
        store.advance(id, 1, CopyEvent.VERIFY)
        store.advance(id, 2, CopyEvent.BEGIN_PUBLISH)
        val reopened = PrivateCopyStager(root)
        val recovered = reopened.recoverInterrupted(id)
        assertEquals(CopyPhase.UNRESOLVED, recovered?.progress?.phase)
        assertEquals(recovered, reopened.recoverInterrupted(id))
        assertNull(reopened.recoverInterrupted(UUID.randomUUID()))
    }
}
