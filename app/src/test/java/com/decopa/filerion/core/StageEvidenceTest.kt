package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StageEvidenceTest {
    @get:Rule val temporary = TemporaryFolder()
    private val id = UUID.fromString("11111111-2222-3333-4444-555555555555")
    private val evidence = StagedCopyEvidence(3, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    private fun source() = ByteArrayInputStream("abc".toByteArray())
    private fun expectIo(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        throw AssertionError("Expected IOException")
    }

    @Test fun atomicEvidenceSurvivesReopen() {
        val root = temporary.newFolder().toPath()
        val store = CopyCheckpointStore(root)
        store.begin(id)
        store.advance(id, 0, CopyEvent.START)
        assertNull(store.recordVerified(id, 0, evidence))
        val saved = store.recordVerified(id, 1, evidence)
        assertEquals(evidence, saved?.evidence)
        assertEquals(saved, CopyCheckpointStore(root).read(id))
        assertNull(store.recordVerified(id, 2, evidence))
    }

    @Test fun legacyCheckpointReadableButNotFreshEvidence() {
        val root = temporary.newFolder().toPath()
        val store = CopyCheckpointStore(root)
        store.begin(id)
        store.advance(id, 0, CopyEvent.START)
        store.advance(id, 1, CopyEvent.VERIFY)
        Files.write(root.resolve("$id.stage"), "abc".toByteArray())
        assertNull(store.read(id)?.evidence)
        expectIo { PrivateCopyStager(root).revalidate(id) }
    }

    @Test fun rejectsMalformedOrInconsistentEvidenceRecords() {
        val root = temporary.newFolder().toPath()
        val path = root.resolve("$id.checkpoint")
        val store = CopyCheckpointStore(root)
        for (record in listOf("2|$id|2|VERIFIED|03|${evidence.sha256}",
            "2|$id|2|VERIFIED|-1|${evidence.sha256}",
            "2|$id|2|VERIFIED|3|bad",
            "2|$id|1|STAGING|3|${evidence.sha256}",
            "2|$id|2|VERIFIED|3|${evidence.sha256.uppercase()}",
            "3|$id|2|VERIFIED|3|${evidence.sha256}")) {
            Files.write(path, record.toByteArray())
            expectIo { store.read(id) }
        }
    }

    @Test fun restartRevalidationReadsActualBytesWithoutChangingJournal() {
        val root = temporary.newFolder().toPath()
        val first = PrivateCopyStager(root).stage(id, ::source, 3)
        val reopened = PrivateCopyStager(root)
        val before = Files.readAllBytes(root.resolve("$id.checkpoint"))
        assertEquals(first, reopened.revalidate(id))
        assertArrayEquals(before, Files.readAllBytes(root.resolve("$id.checkpoint")))
    }

    @Test fun equalLengthCorruptionAndLengthChangesRejected() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        stager.stage(id, ::source, 3)
        val path = root.resolve("$id.stage")
        for (bytes in listOf("abd", "ab", "abcd")) {
            Files.write(path, bytes.toByteArray())
            expectIo { stager.revalidate(id) }
        }
        assertEquals(evidence, stager.checkpoint(id)?.evidence)
    }

    @Test fun missingOrSymlinkStageRejectedWithoutFollowingTarget() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        stager.stage(id, ::source, 3)
        val path = root.resolve("$id.stage")
        Files.delete(path)
        expectIo { stager.revalidate(id) }
        val other = Files.write(temporary.newFolder().toPath().resolve("other"), "abc".toByteArray())
        Files.createSymbolicLink(path, other)
        expectIo { stager.revalidate(id) }
        assertArrayEquals("abc".toByteArray(), Files.readAllBytes(other))
    }

    @Test fun cancellationAndReentryCannotChangeJournal() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        stager.stage(id, ::source, 3)
        expectIo { stager.revalidate(id, cancelled = {
            expectIo { stager.recoverInterrupted(id) }
            true
        }) }
        assertEquals(CopyPhase.VERIFIED, stager.checkpoint(id)?.progress?.phase)
        assertEquals(evidence, stager.revalidate(id).evidence)
    }

    @Test fun abandonedRecordRetainsHistoryButCannotRevalidate() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        stager.stage(id, ::source, 3)
        val abandoned = stager.recoverInterrupted(id)
        assertEquals(CopyPhase.FAILED, abandoned?.progress?.phase)
        assertEquals(evidence, abandoned?.evidence)
        expectIo { stager.revalidate(id) }
    }

    @Test fun loweredWorkspaceBoundRejectsRevalidation() {
        val root = temporary.newFolder().toPath()
        PrivateCopyStager(root).stage(id, ::source, 3)
        expectIo { PrivateCopyStager(root, workspaceBytes = 2).revalidate(id) }
    }

    @Test fun historicalEvidenceCannotAuthorizeUncertainPublication() {
        val root = temporary.newFolder().toPath()
        PrivateCopyStager(root).stage(id, ::source, 3)
        val store = CopyCheckpointStore(root)
        store.advance(id, 2, CopyEvent.BEGIN_PUBLISH)
        val reopened = PrivateCopyStager(root)
        expectIo { reopened.revalidate(id) }
        val unresolved = reopened.recoverInterrupted(id)
        assertEquals(CopyPhase.UNRESOLVED, unresolved?.progress?.phase)
        assertEquals(evidence, unresolved?.evidence)
        expectIo { reopened.revalidate(id) }
    }
}
