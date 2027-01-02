package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrivatePublicationTest {
    @get:Rule val temporary = TemporaryFolder()
    private val id = UUID.fromString("11111111-2222-3333-4444-555555555555")
    private fun source() = ByteArrayInputStream("abc".toByteArray())
    private fun expectIo(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        throw AssertionError("Expected IOException")
    }

    @Test fun publishesVerifiedBytesAndRecordsObservedCommit() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        val published = stager.publishPrivate(receipt)
        assertEquals(PrivatePublicationReceipt(id, receipt.evidence), published)
        assertArrayEquals("abc".toByteArray(), Files.readAllBytes(root.resolve("$id.published")))
        assertTrue(Files.isSameFile(root.resolve("$id.stage"), root.resolve("$id.published")))
        assertEquals(CopyCheckpoint(id, 4, CopyProgress(CopyPhase.COMMITTED), receipt.evidence), stager.checkpoint(id))
        assertEquals(published, PrivateCopyStager(root).revalidatePublication(id))
    }

    @Test fun existingTargetNeverOverwrittenEvenWhenIdentical() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        val target = root.resolve("$id.published")
        for (text in listOf("original", "abc")) {
            Files.write(target, text.toByteArray())
            expectIo { stager.publishPrivate(receipt) }
            assertArrayEquals(text.toByteArray(), Files.readAllBytes(target))
            assertEquals(CopyPhase.VERIFIED, stager.checkpoint(id)?.progress?.phase)
        }
    }

    @Test fun danglingTargetSymlinkNeverFollowedOrReplaced() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        val outside = temporary.newFolder().toPath().resolve("absent")
        val target = Files.createSymbolicLink(root.resolve("$id.published"), outside)
        expectIo { stager.publishPrivate(receipt) }
        assertTrue(Files.isSymbolicLink(target))
        assertFalse(Files.exists(outside))
        assertEquals(CopyPhase.VERIFIED, stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun mismatchedReceiptAndChangedStageFailBeforePublication() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        expectIo { stager.publishPrivate(receipt.copy(evidence = receipt.evidence.copy(bytes = 2))) }
        Files.write(root.resolve("$id.stage"), "abd".toByteArray())
        expectIo { stager.publishPrivate(receipt) }
        assertFalse(Files.exists(root.resolve("$id.published")))
        assertEquals(CopyPhase.VERIFIED, stager.checkpoint(id)?.progress?.phase)
        val second = stager.stage(UUID.randomUUID(),::source,3)
        val stage = root.resolve("${second.operationId}.stage")
        val original = root.resolve("original-stage")
        val replacement = Files.write(root.resolve("replacement-stage"),"abc".toByteArray())
        var swapped = false
        expectIo { stager.publishPrivate(second) {
            if (!swapped && stager.checkpoint(second.operationId)?.progress?.phase == CopyPhase.PUBLISHING) {
                swapped = true
                Files.move(stage,original)
                Files.move(replacement,stage)
            }
            false
        } }
        assertTrue(swapped)
        assertFalse(Files.exists(root.resolve("${second.operationId}.published")))
        assertEquals(CopyPhase.UNRESOLVED,stager.checkpoint(second.operationId)?.progress?.phase)
        assertFalse(Files.isSameFile(original,stage))
    }

    @Test fun cancellationBeforeEffectKeepsVerifiedState() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        expectIo { stager.publishPrivate(receipt, cancelled = { true }) }
        assertFalse(Files.exists(root.resolve("$id.published")))
        assertEquals(CopyPhase.VERIFIED, stager.checkpoint(id)?.progress?.phase)

        // Cancellation becomes visible only after the publication intent
        // is persisted. No link may be created, even though the journal
        // conservatively remains protected/uncertain and cannot be replayed.
        expectIo { stager.publishPrivate(receipt) {
            stager.checkpoint(id)?.progress?.phase == CopyPhase.PUBLISHING
        } }
        assertFalse(Files.exists(root.resolve("$id.published")))
        assertEquals(CopyPhase.UNRESOLVED,stager.checkpoint(id)?.progress?.phase)
        assertArrayEquals("abc".toByteArray(),Files.readAllBytes(root.resolve("$id.stage")))
        expectIo { stager.publishPrivate(receipt) }
        expectIo { stager.discardVerified(receipt) }
    }

    @Test fun cancellationAfterLinkRecordsUnresolvedAndNeverReplays() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        val target = root.resolve("$id.published")
        expectIo { stager.publishPrivate(receipt, cancelled = { Files.exists(target) }) }
        assertEquals(CopyPhase.UNRESOLVED, stager.checkpoint(id)?.progress?.phase)
        assertArrayEquals("abc".toByteArray(), Files.readAllBytes(target))
        val reopened = PrivateCopyStager(root)
        expectIo { reopened.publishPrivate(receipt) }
        expectIo { reopened.discardVerified(receipt) }
        expectIo { reopened.revalidatePublication(id) }
        assertTrue(Files.exists(root.resolve("$id.stage")))
    }

    @Test fun conflictAtActualLinkCannotReplaceExistingTarget() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        val target = root.resolve("$id.published")
        // Fault injection only: violate trusted workspace isolation after preflight.
        expectIo { stager.publishPrivate(receipt, cancelled = {
            if (Files.notExists(target)) Files.write(target, "foreign".toByteArray())
            false
        }) }
        assertArrayEquals("foreign".toByteArray(), Files.readAllBytes(target))
        assertEquals(CopyPhase.UNRESOLVED, stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun restartInPublishingPhaseNeverInfersSuccessOrRepeats() {
        val root = temporary.newFolder().toPath()
        val receipt = PrivateCopyStager(root).stage(id, ::source, 3)
        CopyCheckpointStore(root).advance(id, 2, CopyEvent.BEGIN_PUBLISH)
        Files.createLink(root.resolve("$id.published"), root.resolve("$id.stage"))
        val reopened = PrivateCopyStager(root)
        assertEquals(CopyPhase.UNRESOLVED, reopened.recoverInterrupted(id)?.progress?.phase)
        expectIo { reopened.publishPrivate(receipt) }
        expectIo { reopened.revalidatePublication(id) }
        assertArrayEquals("abc".toByteArray(), Files.readAllBytes(root.resolve("$id.published")))
    }

    @Test fun committedPublicationCannotBeReplayedOrDiscarded() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        stager.publishPrivate(receipt)
        expectIo { stager.publishPrivate(receipt) }
        expectIo { stager.discardVerified(receipt) }
        assertEquals(CopyPhase.COMMITTED, stager.recoverInterrupted(id)?.progress?.phase)
    }

    @Test fun publicationQuotaCheckedBeforeEffect() {
        val root = temporary.newFolder().toPath()
        val receipt = PrivateCopyStager(root).stage(id, ::source, 3)
        val lower = PrivateCopyStager(root, workspaceBytes = 515)
        expectIo { lower.publishPrivate(receipt) }
        assertFalse(Files.exists(root.resolve("$id.published")))
        assertEquals(CopyPhase.VERIFIED, lower.checkpoint(id)?.progress?.phase)
    }

    @Test fun publicationReadbackRejectsCorruptionAndMissingTarget() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        stager.publishPrivate(receipt)
        val target = Files.write(root.resolve("$id.published"), "abd".toByteArray())
        expectIo { stager.revalidatePublication(id) }
        Files.delete(target)
        expectIo { stager.revalidatePublication(id) }
        assertEquals(CopyPhase.COMMITTED, stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun publicationCallbackCannotReenterMutatingOperations() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        val result = stager.publishPrivate(receipt, cancelled = {
            expectIo { stager.publishPrivate(receipt) }
            expectIo { stager.discardVerified(receipt) }
            expectIo { stager.recoverInterrupted(id) }
            false
        })
        assertEquals(receipt.evidence, result.evidence)
    }
}
