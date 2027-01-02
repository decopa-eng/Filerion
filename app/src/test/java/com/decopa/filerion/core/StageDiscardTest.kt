package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StageDiscardTest {
    @get:Rule val temporary = TemporaryFolder()
    private val id = UUID.fromString("11111111-2222-3333-4444-555555555555")
    private val known = StagedCopyEvidence(3, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    private fun input() = ByteArrayInputStream("abc".toByteArray())
    private fun expectIo(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        throw AssertionError("Expected IOException")
    }

    @Test fun explicitDiscardRetainsTombstoneAndPreventsReuse() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::input, 3)
        assertEquals(StageDiscardResult.REMOVED, stager.discardVerified(receipt))
        assertFalse(Files.exists(root.resolve("$id.stage")))
        assertEquals(CopyCheckpoint(id, 3, CopyProgress(CopyPhase.CANCELLED), known), stager.checkpoint(id))
        expectIo { stager.revalidate(id) }
        expectIo { stager.stage(id, { error("Must not reopen") }, 3) }
        assertEquals(StageDiscardResult.ALREADY_ABSENT, PrivateCopyStager(root).discardVerified(receipt))
    }

    @Test fun discardReclaimsPayloadBudgetEvenAfterQuotaLowered() {
        val root = temporary.newFolder().toPath()
        val payload = ByteArray(300) { 1 }
        val receipt = PrivateCopyStager(root).stage(id, { ByteArrayInputStream(payload) }, 300)
        val lower = PrivateCopyStager(root, workspaceBytes = 1024)
        expectIo { lower.stage(UUID.randomUUID(), { error("Must not open") }, 300) }
        assertEquals(StageDiscardResult.REMOVED, PrivateCopyStager(root, workspaceBytes = 2).discardVerified(receipt))
        assertEquals(300L, lower.stage(UUID.randomUUID(), { ByteArrayInputStream(payload) }, 300).evidence.bytes)
    }

    @Test fun wrongReceiptCannotRemoveOrCancel() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::input, 3)
        expectIo { stager.discardVerified(receipt.copy(evidence = known.copy(bytes = 2))) }
        expectIo { stager.discardVerified(receipt.copy(operationId = UUID.randomUUID())) }
        assertEquals(CopyPhase.VERIFIED, stager.checkpoint(id)?.progress?.phase)
        assertArrayEquals("abc".toByteArray(), Files.readAllBytes(root.resolve("$id.stage")))
    }

    @Test fun changedStageRetainedBeforeCancellation() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::input, 3)
        val path = Files.write(root.resolve("$id.stage"), "abd".toByteArray())
        expectIo { stager.discardVerified(receipt) }
        assertEquals(CopyPhase.VERIFIED, stager.checkpoint(id)?.progress?.phase)
        assertArrayEquals("abd".toByteArray(), Files.readAllBytes(path))
    }

    @Test fun unknownOrPartialFileIsNotEligible() {
        val root = temporary.newFolder().toPath()
        val path = Files.write(root.resolve("$id.stage"), "abc".toByteArray())
        val stager = PrivateCopyStager(root)
        val receipt = PrivateStageReceipt(id, known)
        expectIo { stager.discardVerified(receipt) }
        val store = CopyCheckpointStore(root)
        store.begin(id)
        store.advance(id, 0, CopyEvent.START)
        store.advance(id, 1, CopyEvent.FAIL)
        expectIo { stager.discardVerified(receipt) }
        assertArrayEquals("abc".toByteArray(), Files.readAllBytes(path))
    }

    @Test fun unresolvedPublicationCannotDiscard() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::input, 3)
        CopyCheckpointStore(root).advance(id, 2, CopyEvent.BEGIN_PUBLISH)
        expectIo { stager.discardVerified(receipt) }
        stager.recoverInterrupted(id)
        expectIo { stager.discardVerified(receipt) }
        assertEquals(CopyPhase.UNRESOLVED, stager.checkpoint(id)?.progress?.phase)
        assertTrue(Files.exists(root.resolve("$id.stage")))
    }

    @Test fun cancellationBeforeDiscardPreservesStateAndData() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::input, 3)
        expectIo { stager.discardVerified(receipt, cancelled = { true }) }
        assertEquals(CopyPhase.VERIFIED, stager.checkpoint(id)?.progress?.phase)
        assertTrue(Files.exists(root.resolve("$id.stage")))
        expectIo {
            stager.discardVerified(receipt) {
                stager.checkpoint(id)?.progress?.phase == CopyPhase.CANCELLED
            }
        }
        assertEquals(CopyPhase.CANCELLED,stager.checkpoint(id)?.progress?.phase)
        assertArrayEquals("abc".toByteArray(),Files.readAllBytes(root.resolve("$id.stage")))
        val unexpected = Files.write(root.resolve("$id.published"),"abc".toByteArray())
        expectIo { stager.discardVerified(receipt) }
        assertTrue(Files.exists(root.resolve("$id.stage")))
        assertArrayEquals("abc".toByteArray(),Files.readAllBytes(unexpected))
    }

    @Test fun restartAfterCancellationBeforeUnlinkRechecksAndRemoves() {
        val root = temporary.newFolder().toPath()
        val receipt = PrivateCopyStager(root).stage(id, ::input, 3)
        CopyCheckpointStore(root).advance(id, 2, CopyEvent.CANCEL)
        val reopened = PrivateCopyStager(root)
        assertEquals(StageDiscardResult.REMOVED, reopened.discardVerified(receipt))
        assertEquals(StageDiscardResult.ALREADY_ABSENT, reopened.discardVerified(receipt))
    }

    @Test fun missingVerifiedStageDoesNotClaimRemoval() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::input, 3)
        Files.delete(root.resolve("$id.stage"))
        expectIo { stager.discardVerified(receipt) }
        assertEquals(CopyPhase.VERIFIED, stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun symlinkIsNeitherFollowedNorRemoved() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::input, 3)
        val path = root.resolve("$id.stage")
        val other = Files.write(temporary.newFolder().toPath().resolve("outside"), "abc".toByteArray())
        Files.delete(path)
        Files.createSymbolicLink(path, other)
        expectIo { stager.discardVerified(receipt) }
        assertTrue(Files.isSymbolicLink(path))
        assertArrayEquals("abc".toByteArray(), Files.readAllBytes(other))
    }

    @Test fun changedCancelledStageCannotBeRemovedOnRetry() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::input, 3)
        CopyCheckpointStore(root).advance(id, 2, CopyEvent.CANCEL)
        val path = Files.write(root.resolve("$id.stage"), "abd".toByteArray())
        expectIo { PrivateCopyStager(root).discardVerified(receipt) }
        assertArrayEquals("abd".toByteArray(), Files.readAllBytes(path))
        assertEquals(CopyPhase.CANCELLED, stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun discardCallbackCannotReenterMutation() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::input, 3)
        assertEquals(StageDiscardResult.REMOVED, stager.discardVerified(receipt, cancelled = {
            expectIo { stager.discardVerified(receipt) }
            expectIo { stager.recoverInterrupted(id) }
            false
        }))
    }

    @Test fun failedRecoveredVerifiedStageIsRetainedForReview() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::input, 3)
        stager.recoverInterrupted(id)
        expectIo { stager.discardVerified(receipt) }
        assertEquals(CopyPhase.FAILED, stager.checkpoint(id)?.progress?.phase)
        assertTrue(Files.exists(root.resolve("$id.stage")))
    }
}
