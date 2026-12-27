package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PublishedStageReleaseTest {
    @get:Rule val temporary = TemporaryFolder()
    private val id = UUID.fromString("11111111-2222-3333-4444-555555555555")
    private fun source() = ByteArrayInputStream("abc".toByteArray())
    private fun expectIo(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        throw AssertionError("Expected IOException")
    }

    @Test fun releaseRetainsPublishedBytesAndCommittedCheckpoint() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.publishPrivate(stager.stage(id, ::source, 3))
        val before = stager.checkpoint(id)
        assertEquals(StageDiscardResult.REMOVED, stager.releasePublishedStage(receipt))
        assertFalse(Files.exists(root.resolve("$id.stage")))
        assertArrayEquals("abc".toByteArray(), Files.readAllBytes(root.resolve("$id.published")))
        assertEquals(before, stager.checkpoint(id))
        assertEquals(receipt, PrivateCopyStager(root).revalidatePublication(id))
        assertEquals(StageDiscardResult.ALREADY_ABSENT, PrivateCopyStager(root).releasePublishedStage(receipt))
        expectIo { stager.stage(id, { error("Must not reopen") }, 3) }
    }

    @Test fun retryDoesNotClaimAbsenceWhenPublishedFileIsMissing() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.publishPrivate(stager.stage(id, ::source, 3))
        stager.releasePublishedStage(receipt)
        Files.delete(root.resolve("$id.published"))
        expectIo { stager.releasePublishedStage(receipt) }
    }

    @Test fun wrongReceiptAndUnresolvedStateCannotRelease() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val stage = stager.stage(id, ::source, 3)
        val receipt = PrivatePublicationReceipt(id, stage.evidence)
        expectIo { stager.releasePublishedStage(receipt) }
        CopyCheckpointStore(root).advance(id, 2, CopyEvent.BEGIN_PUBLISH)
        stager.recoverInterrupted(id)
        expectIo { stager.releasePublishedStage(receipt) }
        assertTrue(Files.exists(root.resolve("$id.stage")))
        val other = UUID.randomUUID()
        val published = stager.publishPrivate(stager.stage(other, ::source, 3))
        expectIo { stager.releasePublishedStage(published.copy(evidence = published.evidence.copy(bytes = 2))) }
        assertTrue(Files.exists(root.resolve("$other.stage")))
    }

    @Test fun identicalButUnrelatedStageIsNotDeleted() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.publishPrivate(stager.stage(id, ::source, 3))
        val stage = root.resolve("$id.stage")
        Files.delete(stage)
        Files.write(stage, "abc".toByteArray())
        expectIo { stager.releasePublishedStage(receipt) }
        assertArrayEquals("abc".toByteArray(), Files.readAllBytes(stage))
    }

    @Test fun corruptTargetPreservesBothNames() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.publishPrivate(stager.stage(id, ::source, 3))
        val target = Files.write(root.resolve("$id.published"), "abd".toByteArray())
        expectIo { stager.releasePublishedStage(receipt) }
        assertTrue(Files.exists(root.resolve("$id.stage")))
        assertArrayEquals("abd".toByteArray(), Files.readAllBytes(target))
    }

    @Test fun stageSymlinkIsNotUnlinked() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.publishPrivate(stager.stage(id, ::source, 3))
        val stage = root.resolve("$id.stage")
        Files.delete(stage)
        Files.createSymbolicLink(stage, root.resolve("$id.published"))
        expectIo { stager.releasePublishedStage(receipt) }
        assertTrue(Files.isSymbolicLink(stage))
    }

    @Test fun cancellationAndReentryKeepPublishedFile() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.publishPrivate(stager.stage(id, ::source, 3))
        expectIo { stager.releasePublishedStage(receipt, cancelled = { true }) }
        assertTrue(Files.exists(root.resolve("$id.stage")))
        assertEquals(StageDiscardResult.REMOVED, stager.releasePublishedStage(receipt, cancelled = {
            expectIo { stager.releasePublishedStage(receipt) }
            expectIo { stager.recoverInterrupted(id) }
            false
        }))
        assertEquals(receipt, stager.revalidatePublication(id))
    }

    @Test fun releaseRecoversLogicalQuotaWithoutRemovingPayload() {
        val root = temporary.newFolder().toPath()
        val bytes = ByteArray(300) { 1 }
        val stager = PrivateCopyStager(root)
        val receipt = stager.publishPrivate(stager.stage(id, { ByteArrayInputStream(bytes) }, 300))
        val lower = PrivateCopyStager(root, workspaceBytes = 1400)
        expectIo { lower.stage(UUID.randomUUID(), { error("Must not open") }, 300) }
        assertEquals(StageDiscardResult.REMOVED, lower.releasePublishedStage(receipt))
        assertEquals(300L, lower.stage(UUID.randomUUID(), { ByteArrayInputStream(bytes) }, 300).evidence.bytes)
        assertArrayEquals(bytes, Files.readAllBytes(root.resolve("$id.published")))
    }
}
