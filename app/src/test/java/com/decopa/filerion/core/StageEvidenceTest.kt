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
        val path = root.resolve("$id.checkpoint")
        val encoded = Files.readAllBytes(path)
        assertTrue(encoded.toString(Charsets.UTF_8).startsWith("5|"))
        val changed = encoded.toString(Charsets.UTF_8).replace("|VERIFIED|3|","|VERIFIED|4|")
        assertNotEquals(encoded.toString(Charsets.UTF_8),changed)
        Files.write(path,changed.toByteArray())
        expectIo { store.read(id) }
        expectIo { store.begin(id) }
        expectIo { store.advance(id,2,CopyEvent.CANCEL) }
        assertArrayEquals(changed.toByteArray(),Files.readAllBytes(path))
        Files.write(path,encoded)
        assertEquals(saved,store.read(id))
    }

    @Test fun legacyCheckpointReadableButNotFreshEvidence() {
        val root = temporary.newFolder().toPath()
        val store = CopyCheckpointStore(root)
        val path = root.resolve("$id.checkpoint")
        val legacy = "1|$id|2|VERIFIED".toByteArray()
        Files.write(path,legacy)
        Files.write(root.resolve("$id.stage"), "abc".toByteArray())
        assertNull(store.read(id)?.evidence)
        assertArrayEquals(legacy,Files.readAllBytes(path))
        expectIo { PrivateCopyStager(root).revalidate(id) }
        // Valid legacy v2–v4 records remain readable. Only a legal
        // transition writes v5, preserving exact existing bindings.
        val target = "a".repeat(64)
        val merge = "b".repeat(64)
        for (record in listOf("2|$id|2|VERIFIED|3|${evidence.sha256}",
            "3|$id|3|PUBLISHING|3|${evidence.sha256}|$target",
            "4|$id|3|PUBLISHING|33554432|${evidence.sha256}|$target|$merge")) {
            Files.write(path,record.toByteArray())
            val old = requireNotNull(store.read(id))
            assertEquals(record,Files.readAllBytes(path).toString(Charsets.UTF_8))
            val next = requireNotNull(store.advance(id,old.revision,CopyEvent.INTERRUPTED))
            assertEquals(old.evidence,next.evidence)
            assertEquals(old.externalTargetSha256,next.externalTargetSha256)
            assertEquals(old.mergeSourcesSha256,next.mergeSourcesSha256)
            assertTrue(Files.size(path) <= CopyCheckpointStore.MAX_RECORD_BYTES.toLong())
            assertTrue(Files.readAllBytes(path).toString(Charsets.UTF_8).startsWith("5|"))
            assertEquals(next,CopyCheckpointStore(root).read(id))
        }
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
