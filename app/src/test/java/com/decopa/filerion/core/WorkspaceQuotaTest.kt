package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkspaceQuotaTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun id() = UUID.randomUUID()
    private fun source() = ByteArrayInputStream(byteArrayOf(1, 2, 3))
    private fun expectIo(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        throw AssertionError("Expected IOException")
    }

    @Test fun exactAdmissionBoundaryAndOverflowSafe() {
        val root = temporary.newFolder().toPath()
        WorkspaceQuota(515, 3).admit(root, 3)
        expectIo { WorkspaceQuota(514, 3).admit(root, 3) }
        expectIo { WorkspaceQuota(Long.MAX_VALUE, 3).admit(root, Long.MAX_VALUE) }
    }

    @Test fun knownSizeUsesActualBoundRatherThanMaximum() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root, workspaceBytes = 515)
        assertEquals(3L, stager.stage(id(), ::source, Long.MAX_VALUE, expectedBytes = 3).evidence.bytes)
    }

    @Test fun unknownSizeMustFitBeforeSourceOpens() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root, workspaceBytes = 515)
        val operation = id()
        expectIo { stager.stage(operation, { error("Must not open") }, 4) }
        assertNull(stager.checkpoint(operation))
    }

    @Test fun retainedUnknownFileCountsAgainstBudget() {
        val root = temporary.newFolder().toPath()
        val unknown = Files.write(root.resolve("unclassified"), ByteArray(10))
        val stager = PrivateCopyStager(root, workspaceBytes = 524)
        expectIo { stager.stage(id(), { error("Must not open") }, 3) }
        assertEquals(10L, Files.size(unknown))
    }

    @Test fun restartCountsExistingStagesAndJournals() {
        val root = temporary.newFolder().toPath()
        val first = id()
        PrivateCopyStager(root).stage(first, ::source, 3)
        val reopened = PrivateCopyStager(root, workspaceBytes = 515)
        val second = id()
        expectIo { reopened.stage(second, { error("Must not open") }, 3) }
        assertNull(reopened.checkpoint(second))
        assertEquals(CopyPhase.VERIFIED, reopened.checkpoint(first)?.progress?.phase)
    }

    @Test fun entryLimitIncludesEmptyFilesAndJournalHeadroom() {
        val root = temporary.newFolder().toPath()
        Files.createFile(root.resolve("unknown"))
        expectIo { WorkspaceQuota(1024, 3).admit(root, 0) }
        WorkspaceQuota(1024, 4).admit(root, 0)
    }

    @Test fun unexpectedSymlinkOrDirectoryBlocksAdmission() {
        val root = temporary.newFolder().toPath()
        val other = temporary.newFolder().toPath()
        val link = Files.createSymbolicLink(root.resolve("link"), other)
        expectIo { WorkspaceQuota(1024, 8).admit(root, 0) }
        Files.delete(link)
        Files.createDirectory(root.resolve("nested"))
        expectIo { WorkspaceQuota(1024, 8).admit(root, 0) }
    }

    @Test fun externalPublicationReservesOnlyOneJournalTemp() {
        val root = temporary.newFolder().toPath()
        Files.write(root.resolve("existing.stage"), ByteArray(100))
        val journal = Files.write(root.resolve("existing.checkpoint"), ByteArray(128))
        WorkspaceQuota(612, 3).admitExternalPublication(root, journal)
        expectIo { WorkspaceQuota(611, 3).admitExternalPublication(root, journal) }
        expectIo { WorkspaceQuota(612, 3).admit(root, 0) }
        Files.createFile(root.resolve("extra"))
        expectIo { WorkspaceQuota(612, 3).admitExternalPublication(root, journal) }
    }

    @Test fun externalPublicationStillRejectsUnrecognizedEntries() {
        val root = temporary.newFolder().toPath()
        val journal = Files.write(root.resolve("existing.checkpoint"), ByteArray(128))
        Files.createDirectory(root.resolve("nested"))
        expectIo { WorkspaceQuota(1024, 8).admitExternalPublication(root, journal) }
    }

    @Test fun reentrantStageAndRecoveryCannotMutateActiveOperation() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val first = id()
        val second = id()
        stager.stage(first, {
            expectIo { stager.stage(second, { error("Must not open") }, 3) }
            expectIo { stager.recoverInterrupted(first) }
            source()
        }, 3)
        assertEquals(CopyPhase.VERIFIED, stager.checkpoint(first)?.progress?.phase)
        assertNull(stager.checkpoint(second))
    }

    @Test fun failedOperationReleasesExecutionGuardButRetainsFiles() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val first = id()
        expectIo { stager.stage(first, ::source, 2) }
        assertEquals(CopyPhase.FAILED, stager.checkpoint(first)?.progress?.phase)
        assertEquals(3L, stager.stage(id(), ::source, 3).evidence.bytes)
        assertTrue(Files.exists(root.resolve("$first.stage")))
    }
}
