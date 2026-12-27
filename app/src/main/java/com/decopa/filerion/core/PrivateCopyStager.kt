package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID

data class PrivateStageReceipt(val operationId: UUID, val evidence: StagedCopyEvidence)

enum class StageDiscardResult { REMOVED, ALREADY_ABSENT }

/**
 * Single-owner staging inside a dedicated, trusted app-private directory.
 * Never pass a user-selected directory. Call off the UI thread; do not share
 * the directory with other instances/processes or callbacks that modify it.
 * No publication or user-file deletion API. Only explicitly discarded, evidence-matched
 * private stages may be removed; unknown and incomplete files remain for review.
 * Each operation is admitted against the retained workspace's logical byte and entry bounds.
 */
class PrivateCopyStager(private val directory: Path,
                        private val workspaceBytes: Long = 512L * 1024 * 1024,
                        workspaceEntries: Int = 1024) {
    private val quota = WorkspaceQuota(workspaceBytes, workspaceEntries)
    private var staging = false
    init {
        Files.createDirectories(directory)
        require(Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
    }

    private val checkpoints = CopyCheckpointStore(directory)
    private fun stagePath(id: UUID) = directory.resolve("$id.stage")

    @Synchronized
    fun stage(id: UUID, openSource: () -> InputStream, maxBytes: Long,
              expectedBytes: Long? = null, cancelled: () -> Boolean = { false }): PrivateStageReceipt {
        if (staging) throw IOException("A staging operation is active")
        staging = true
        try {
            return stageOwned(id, openSource, maxBytes, expectedBytes, cancelled)
        } finally {
            staging = false
        }
    }

    private fun stageOwned(id: UUID, openSource: () -> InputStream, maxBytes: Long,
                           expectedBytes: Long?, cancelled: () -> Boolean): PrivateStageReceipt {
        require(maxBytes >= 0 && (expectedBytes == null || expectedBytes >= 0))
        if (expectedBytes != null && expectedBytes > maxBytes) throw IOException("Size exceeds staging budget")
        val path = stagePath(id)
        if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) throw IOException("Stage already exists or is inaccessible")
        quota.admit(directory, expectedBytes ?: maxBytes)
        if (checkpoints.begin(id) == null) throw IOException("Operation already exists")
        val started = checkpoints.advance(id, 0, CopyEvent.START)
            ?: throw IOException("Cannot enter staging phase")
        val evidence = try {
            StagedCopy.verify(openSource, { createStage(path) }, {
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw IOException("Invalid stage")
                Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)
            }, maxBytes, expectedBytes, cancelled)
        } catch (failure: Exception) {
            // Never remove a stage or repeat an effect after an uncertain journal write.
            val event = if (failure is StagedCopy.Cancelled) CopyEvent.CANCEL else CopyEvent.FAIL
            try {
                if (checkpoints.advance(id, started.revision, event) == null) {
                    throw IOException("Staging failure checkpoint rejected")
                }
            } catch (journalFailure: Exception) {
                failure.addSuppressed(journalFailure)
            }
            throw failure
        }
        // If this write fails, preserve the stage and reconcile the journal later.
        if (checkpoints.recordVerified(id, started.revision, evidence) == null) {
            throw IOException("Verification checkpoint rejected")
        }
        return PrivateStageReceipt(id, evidence)
    }

    @Synchronized
    fun checkpoint(id: UUID): CopyCheckpoint? = checkpoints.read(id)

    /**
     * Explicit restart reconciliation, with no file effects or automatic replay.
     * A prior VERIFIED state is not fresh evidence. Explicit revalidate is read-only;
     * this recovery method instead abandons the interrupted operation conservatively.
     * PUBLISHING can only become UNRESOLVED; this class cannot publish.
     */
    @Synchronized
    fun recoverInterrupted(id: UUID): CopyCheckpoint? {
        if (staging) throw IOException("A staging operation is active")
        val current = checkpoints.read(id) ?: return null
        return when (current.progress.phase) {
            CopyPhase.PLANNED, CopyPhase.STAGING, CopyPhase.VERIFIED, CopyPhase.PUBLISHING ->
                checkpoints.advance(id, current.revision, CopyEvent.INTERRUPTED)
                    ?: throw IOException("Recovery checkpoint rejected")
            else -> current
        }
    }

    /**
     * Check retained bytes against the atomic historical checkpoint, including after restart.
     * No mutation, source-version/durability proof, or authorization for publication/deletion.
     * Legacy records without evidence and non-VERIFIED phases cannot be revalidated.
     */
    @Synchronized
    fun revalidate(id: UUID, cancelled: () -> Boolean = { false }): PrivateStageReceipt {
        if (staging) throw IOException("A staging operation is active")
        staging = true
        try {
            val current = checkpoints.read(id) ?: throw IOException("Missing checkpoint")
            val evidence = current.evidence ?: throw IOException("Missing historical evidence")
            if (current.progress.phase != CopyPhase.VERIFIED || evidence.bytes > workspaceBytes) {
                throw IOException("Stage is not eligible for revalidation")
            }
            return PrivateStageReceipt(id, verifyRetained(id, evidence, cancelled))
        } finally {
            staging = false
        }
    }

    /**
     * Explicitly discard a verified private stage, never a user file.
     * The caller must authorize this exact operation/receipt on each call.
     * Record cancellation before unlinking, so a failed journal write cannot remove
     * the stage. A retry must recheck the receipt and bytes; absent means observed
     * absence, not proof of deletion or power-loss durability. Keep the checkpoint
     * as a tombstone to prevent reuse. Unknown, partial and uncertain-publication
     * records are ineligible. Caller-provided exact receipt bounds the read even
     * if the workspace quota has subsequently been lowered.
     */
    @Synchronized
    fun discardVerified(receipt: PrivateStageReceipt,
                        cancelled: () -> Boolean = { false }): StageDiscardResult {
        if (staging) throw IOException("A staging operation is active")
        staging = true
        try {
            val id = receipt.operationId
            val current = checkpoints.read(id) ?: throw IOException("Missing checkpoint")
            if (current.evidence != receipt.evidence) throw IOException("Discard receipt mismatch")
            val verified = current.progress.phase == CopyPhase.VERIFIED && current.revision == 2L
            val previouslyCancelled = current.progress.phase == CopyPhase.CANCELLED && current.revision == 3L
            if (!verified && !previouslyCancelled) throw IOException("Stage not eligible for discard")
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            val path = stagePath(id)
            if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
                if (previouslyCancelled) return StageDiscardResult.ALREADY_ABSENT
                throw IOException("Verified stage is missing")
            }
            verifyRetained(id, receipt.evidence, cancelled)
            if (verified && checkpoints.advance(id, current.revision, CopyEvent.CANCEL) == null) {
                throw IOException("Discard checkpoint rejected")
            }
            // No caller callbacks after the verified read and cancellation checkpoint.
            // The dedicated workspace must remain single-owner for this path to be safe.
            if (Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            Files.delete(path)
            return StageDiscardResult.REMOVED
        } finally {
            staging = false
        }
    }

    private fun verifyRetained(id: UUID, evidence: StagedCopyEvidence,
                               cancelled: () -> Boolean): StagedCopyEvidence {
        val path = stagePath(id)
        return StagedCopy.revalidate({
            val attrs = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            if (!attrs.isRegularFile || attrs.size() != evidence.bytes) throw IOException("Invalid stage")
            Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)
        }, evidence, cancelled)
    }

    private fun createStage(path: Path): OutputStream {
        val channel = FileChannel.open(path, StandardOpenOption.CREATE_NEW,
            StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)
        val output = Channels.newOutputStream(channel)
        return object : OutputStream() {
            override fun write(b: Int) = output.write(b)
            override fun write(b: ByteArray, off: Int, len: Int) = output.write(b, off, len)
            override fun close() {
                channel.use { it.force(true) }
            }
        }
    }
}
