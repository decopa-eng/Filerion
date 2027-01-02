package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.FileAlreadyExistsException
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID

data class PrivateStageReceipt(val operationId: UUID, val evidence: StagedCopyEvidence)

enum class StageDiscardResult { REMOVED, ALREADY_ABSENT }

data class PrivatePublicationReceipt(val operationId: UUID, val evidence: StagedCopyEvidence)

/**
 * Single-owner staging inside a dedicated, trusted app-private directory.
 * Never pass a user-selected directory. Call off the UI thread; do not share
 * the directory with other instances/processes or callbacks that modify it.
 * Private publication is restricted to a deterministic new name. An internal
 * trusted new-document adapter also supports explicitly selected fresh exports.
 * No arbitrary existing target or user-file deletion API. Unknown and incomplete
 * files remain for review.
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
    private fun publishedPath(id: UUID) = directory.resolve("$id.published")

    @Synchronized
    fun stage(id: UUID, openSource: () -> InputStream, maxBytes: Long,
              expectedBytes: Long? = null, cancelled: () -> Boolean = { false }): PrivateStageReceipt {
        return stageScoped(id, maxBytes, expectedBytes, cancelled) { consume ->
            consume(openSource, { false })
        }
    }

    /**
     * Trusted synchronous source adapter. Its scope pre/post checks enclose the
     * entire stream copy and readback, and must finish before VERIFIED persists.
     * The consumer may be called exactly once, on the calling thread, and not retained.
     */
    @Synchronized
    internal fun stageScoped(id: UUID, maxBytes: Long, expectedBytes: Long?,
                             cancelled: () -> Boolean,
                             withSource: ((() -> InputStream, () -> Boolean) -> Unit) -> Unit): PrivateStageReceipt =
        stageScopedObserved(id, maxBytes, expectedBytes, cancelled, {}, withSource)

    @Synchronized
    internal fun stageScopedObserved(id: UUID, maxBytes: Long, expectedBytes: Long?,
                                     cancelled: () -> Boolean, progress: (TransferProgress) -> Unit,
                                     withSource: ((() -> InputStream, () -> Boolean) -> Unit) -> Unit): PrivateStageReceipt =
        stageScopedObservedLength(id,maxBytes,expectedBytes,cancelled,progress) { consume ->
            withSource { open, stopped -> consume(open,stopped,expectedBytes) }
        }

    /** The trusted adapter may learn a length before opening the source. Reserve
     * the original conservative quota and finish its post-check before VERIFIED. */
    @Synchronized
    internal fun stageScopedObservedLength(id: UUID, maxBytes: Long, expectedBytes: Long?,
                                           cancelled: () -> Boolean, progress: (TransferProgress) -> Unit,
                                           withSource: ((() -> InputStream, () -> Boolean, Long?) -> Unit) -> Unit): PrivateStageReceipt {
        if (staging) throw IOException("A staging operation is active")
        staging = true
        try {
            return stageOwned(id, maxBytes, expectedBytes, cancelled, progress, withSource, null)
        } finally {
            staging = false
        }
    }

    /** Typed representations have independent length, and the retained
     * journal must bind the original provider identity exclusion. */
    @Synchronized
    internal fun stageVirtualRepresentation(id: UUID,sources: MergeSourceExclusion,
                                             cancelled: () -> Boolean,progress: (TransferProgress) -> Unit,
                                             withSource: ((() -> InputStream, () -> Boolean, Long?) -> Unit) -> Unit): PrivateStageReceipt {
        if (staging || sources.count != 1) throw IOException("Invalid typed representation stage")
        staging = true
        try {
            return stageOwned(id,ExportPolicy.MAX_BYTES,null,cancelled,progress,withSource,null,
                mergeSourcesSha256=sources.commitment)
        } finally { staging = false }
    }

    /**
     * Receive a peer snapshot into a fresh private operation. The expected digest
     * and length must come from an independently approved transfer manifest over
     * an authenticated channel, not from the body being copied. The trusted source
     * adapter must finish transport checks and closure before returning.
     * No external publication or overwrite is granted.
     */
    @Synchronized
    internal fun stagePeerSnapshot(id: UUID, approved: StagedCopyEvidence,
                                   cancelled: () -> Boolean = { false },
                                   progress: (TransferProgress) -> Unit = {},
                                   withSource: ((() -> InputStream, () -> Boolean) -> Unit) -> Unit): PrivateStageReceipt {
        if (staging) throw IOException("A staging operation is active")
        if (approved.bytes > PeerReadGrant.MAX_BYTES) throw IOException("Peer snapshot exceeds budget")
        staging = true
        try {
            return stageOwned(id, PeerReadGrant.MAX_BYTES, approved.bytes, cancelled,
                progress, { consume -> withSource { open, stopped -> consume(open,stopped,approved.bytes) } }, approved)
        } finally {
            staging = false
        }
    }

    /** Stage bytes against an independently reviewed expected digest. The
     * adapter must complete its scope checks before VERIFIED can persist. */
    @Synchronized
    internal fun stageScopedExpectedEvidence(id: UUID, maxBytes: Long,
                                             approved: StagedCopyEvidence,
                                             cancelled: () -> Boolean,
                                             withSource: ((() -> InputStream, () -> Boolean) -> Unit) -> Unit): PrivateStageReceipt {
        if (staging) throw IOException("A staging operation is active")
        if (maxBytes < 0 || approved.bytes > maxBytes) throw IOException("Expected evidence exceeds budget")
        staging = true
        try {
            return stageOwned(id,maxBytes,approved.bytes,cancelled,{},
                { consume -> withSource { open, stopped -> consume(open,stopped,approved.bytes) } },approved)
        } finally {
            staging = false
        }
    }

    /** Generated archive bytes are already fully constructed from scoped
     * observations. Bind multi-source exclusions to the existing journal so
     * recovery cannot silently drop the source-set commitment. */
    @Synchronized
    internal fun stageGeneratedArchive(id: UUID, open: () -> InputStream, bytes: Long,
                                       sources: MergeSourceExclusion?,
                                       cancelled: () -> Boolean): PrivateStageReceipt {
        if (staging || bytes !in 22L..ZipCreation.MAX_ARCHIVE_BYTES)
            throw IOException("Generated ZIP outside bound")
        staging = true
        try {
            return stageOwned(id,ZipCreation.MAX_ARCHIVE_BYTES,bytes,cancelled,{},
                { consume -> consume(open,cancelled,bytes) },null,
                mergeSourcesSha256=sources?.commitment)
        } finally { staging = false }
    }

    /** Journal-owned ordered merge. All selected streams, closure and scope
     * post-checks must finish, and the private file must be reread before VERIFIED.
     * No external target identity or publication authority is provided. */
    @Synchronized
    internal fun stageMergedParts(id: UUID, manifest: SplitMerge.Manifest,
                                  sources: MergeSourceExclusion,
                                  withPart: (Int, (() -> InputStream, () -> Boolean) -> Unit) -> Unit,
                                  cancelled: () -> Boolean = { false }): PrivateStageReceipt =
        stageMergedPartsObserved(id,manifest,sources,withPart,{},cancelled)

    @Synchronized
    internal fun stageMergedPartsObserved(id: UUID, manifest: SplitMerge.Manifest,
                                          sources: MergeSourceExclusion,
                                          withPart: (Int, (() -> InputStream, () -> Boolean) -> Unit) -> Unit,
                                          progress: (TransferProgress) -> Unit,
                                          cancelled: () -> Boolean = { false }): PrivateStageReceipt {
        if (staging) throw IOException("A staging operation is active")
        SplitMerge.encode(manifest)
        if (sources.count != manifest.parts.size + 1) throw IOException("Incomplete merge source binding")
        val approved = StagedCopyEvidence(manifest.bytes,manifest.sha256)
        staging = true
        try {
            return stageOwned(id,SplitMerge.MAX_BYTES,approved.bytes,cancelled,progress,
                { _ -> throw IOException("Unexpected stream adapter") },approved,
                { output ->
                    var written = 0L
                    progress(TransferProgress(TransferPass.COPY,0,approved.bytes))
                    // Borrow the output. The journal owner alone forces/closes it.
                    val counted = object : OutputStream() {
                        override fun write(b: Int) {
                            output.write(b)
                            written++
                            progress(TransferProgress(TransferPass.COPY,written,approved.bytes))
                        }
                        override fun write(b: ByteArray, off: Int, len: Int) {
                            output.write(b,off,len)
                            written += len
                            progress(TransferProgress(TransferPass.COPY,written,approved.bytes))
                        }
                    }
                    SplitMerge.writeVerifiedParts(manifest,withPart,counted,cancelled)
                },sources.commitment)
        } finally { staging = false }
    }

    private fun stageOwned(id: UUID, maxBytes: Long, expectedBytes: Long?,
                           cancelled: () -> Boolean, progress: (TransferProgress) -> Unit,
                           withSource: ((() -> InputStream, () -> Boolean, Long?) -> Unit) -> Unit,
                           approvedEvidence: StagedCopyEvidence?,
                           mergeOutput: ((OutputStream) -> Unit)? = null,
                           mergeSourcesSha256: String? = null): PrivateStageReceipt {
        require(maxBytes >= 0 && (expectedBytes == null || expectedBytes >= 0))
        if (expectedBytes != null && expectedBytes > maxBytes) throw IOException("Size exceeds staging budget")
        val path = stagePath(id)
        if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) throw IOException("Stage already exists or is inaccessible")
        if (approvedEvidence != null && (cancelled() || Thread.currentThread().isInterrupted))
            throw StagedCopy.Cancelled()
        quota.admit(directory, expectedBytes ?: maxBytes)
        if (approvedEvidence != null && (cancelled() || Thread.currentThread().isInterrupted))
            throw StagedCopy.Cancelled()
        if (checkpoints.begin(id) == null) throw IOException("Operation already exists")
        val started = checkpoints.advance(id, 0, CopyEvent.START)
            ?: throw IOException("Cannot enter staging phase")
        val evidence = try {
            if (mergeOutput != null) {
                val approved = requireNotNull(approvedEvidence)
                if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
                createStage(path).use { output -> mergeOutput(output) }
                if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
                verifyPath(stagePath(id),approved,cancelled,progress)
            } else {
                var captured: StagedCopyEvidence? = null
                var readbackObservation: BasicFileAttributes? = null
                var invoked = false
                var repeated = false
                val owner = Thread.currentThread()
                var accepting = true
                try {
                    if (approvedEvidence != null && (cancelled() || Thread.currentThread().isInterrupted))
                        throw StagedCopy.Cancelled()
                    withSource { openSource, sourceCancelled, observedBytes ->
                        if (Thread.currentThread() !== owner || !accepting) {
                            throw IOException("Source adapter must be synchronous")
                        }
                        if (invoked) {
                            repeated = true
                            throw IOException("Source adapter repeated")
                        }
                        invoked = true
                        if ((expectedBytes != null && expectedBytes != observedBytes) ||
                            (observedBytes != null && observedBytes !in 0L..maxBytes))
                            throw IOException("Scoped source length outside admitted bound")
                        captured = StagedCopy.verifyObserved(openSource, { createStage(path) }, {
                            readbackObservation = observePrivateRegularFile(path)
                            Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)
                        }, maxBytes, observedBytes, progress) { cancelled() || sourceCancelled() }
                    }
                } finally {
                    accepting = false
                }
                if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
                if (repeated) throw IOException("Source adapter repeated")
                val verified = captured ?: throw IOException("Source adapter did not complete verification")
                requireSamePrivateObservation(requireNotNull(readbackObservation),
                    observePrivateRegularFile(path,verified.bytes))
                if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
                if (approvedEvidence != null && approvedEvidence != verified)
                    throw IOException("Approved stage evidence mismatch")
                verified
            }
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
        if (checkpoints.recordVerified(id, started.revision, evidence, mergeSourcesSha256) == null) {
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
     * PUBLISHING can only become UNRESOLVED; no automatic publication replay.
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
            requireNoPrivatePublication(id)
            if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
                if (previouslyCancelled) return StageDiscardResult.ALREADY_ABSENT
                throw IOException("Verified stage is missing")
            }
            val observed = observePrivateRegularFile(path,receipt.evidence.bytes)
            verifyRetained(id, receipt.evidence, cancelled)
            requireSamePrivateObservation(observed,observePrivateRegularFile(path,receipt.evidence.bytes))
            if (verified && checkpoints.advance(id, current.revision, CopyEvent.CANCEL) == null) {
                throw IOException("Discard checkpoint rejected")
            }
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            unlinkObservedStage(id,receipt.evidence,observed)
            return StageDiscardResult.REMOVED
        } finally {
            staging = false
        }
    }

    /**
     * Publish the already independent private copy under its deterministic operation
     * name. The trusted single-owner workspace is the only supported destination.
     * Uses an exclusive hard link, not an atomic move (which may replace an existing
     * target). No fallback if hard links are unavailable. The original stage and
     * publication alias each other, NOT the external source; neither is writable
     * through this API. Both remain retained and are conservatively charged to quota.
     * COMMITTED means observed publication, not directory/power-loss durability.
     */
    @Synchronized
    fun publishPrivate(receipt: PrivateStageReceipt,
                       cancelled: () -> Boolean = { false }): PrivatePublicationReceipt {
        if (staging) throw IOException("A staging operation is active")
        staging = true
        try {
            val id = receipt.operationId
            val current = checkpoints.read(id) ?: throw IOException("Missing checkpoint")
            if (current.progress.phase != CopyPhase.VERIFIED || current.revision != 2L ||
                current.evidence != receipt.evidence || current.mergeSourcesSha256 != null)
                throw IOException("Publication receipt mismatch")
            val target = publishedPath(id)
            if (!Files.notExists(target, LinkOption.NOFOLLOW_LINKS)) {
                throw FileAlreadyExistsException(target.fileName.toString())
            }
            // Conservative additional logical payload/entry and journal headroom.
            quota.admit(directory, receipt.evidence.bytes)
            val stage = stagePath(id)
            val observed = observePrivateRegularFile(stage,receipt.evidence.bytes)
            verifyRetained(id, receipt.evidence, cancelled)
            requireSamePrivateObservation(observed,observePrivateRegularFile(stage,receipt.evidence.bytes))
            if (checkpoints.advance(id, current.revision, CopyEvent.BEGIN_PUBLISH) == null) {
                throw IOException("Publication checkpoint rejected")
            }
            // From here on, failure is uncertain, never an authorization to retry.
            // The deterministic name is already bound by the checkpoint operation ID.
            try {
                // Journal persistence may take time. Recheck cancellation at
                // the actual effect boundary, not just before BEGIN_PUBLISH.
                if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
                requireSamePrivateObservation(observed,observePrivateRegularFile(stage,receipt.evidence.bytes))
                Files.createLink(target, stage)
                val linked = observePrivateRegularFile(target,receipt.evidence.bytes)
                verifyPath(target, receipt.evidence, cancelled)
                if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
                requireSamePrivateObservation(linked,observePrivateRegularFile(target,receipt.evidence.bytes))
                observePrivateRegularFile(stage,receipt.evidence.bytes)
                if (!Files.isSameFile(stage, target)) throw IOException("Publication identity mismatch")
                if (checkpoints.advance(id, 3, CopyEvent.CONFIRM) == null) {
                    throw IOException("Publication confirmation rejected")
                }
            } catch (failure: Exception) {
                // If confirmation may have been written, do not overwrite a terminal
                // state or claim success. Preserve both files and reconcile later.
                try {
                    val observed = checkpoints.read(id)
                    if (observed?.progress?.phase == CopyPhase.PUBLISHING &&
                        checkpoints.advance(id, observed.revision, CopyEvent.FAIL) == null) {
                        throw IOException("Publication uncertainty checkpoint rejected")
                    }
                } catch (journalFailure: Exception) {
                    failure.addSuppressed(journalFailure)
                }
                if (failure is UnsupportedOperationException) {
                    throw IOException("Exclusive publication unsupported", failure)
                }
                throw failure
            }
            return PrivatePublicationReceipt(id, receipt.evidence)
        } finally {
            staging = false
        }
    }

    /**
     * Export a verified private stage to a freshly created document supplied by
     * a trusted adapter. The picker is a separate user-authorized creation effect.
     * Persist exact destination binding before output, compare both stream passes
     * to the historical stage receipt, and never retry/erase an uncertain target.
     */
    @Synchronized
    internal fun exportNewDocument(receipt: PrivateStageReceipt, target: NewDocumentTarget,
                                   cancelled: () -> Boolean = { false }): NewDocumentReceipt =
        exportNewDocumentObserved(receipt, target, {}, cancelled)

    @Synchronized
    internal fun exportNewDocumentObserved(receipt: PrivateStageReceipt, target: NewDocumentTarget,
                                           progress: (TransferProgress) -> Unit,
                                           cancelled: () -> Boolean): NewDocumentReceipt =
        exportBoundDocument(receipt,target,null,progress,cancelled)

    @Synchronized
    internal fun exportMergedDocument(receipt: PrivateStageReceipt, target: NewDocumentTarget,
                                      sources: MergeSourceExclusion, progress: (TransferProgress) -> Unit = {},
                                      cancelled: () -> Boolean = { false }): NewDocumentReceipt =
        exportBoundDocument(receipt,target,sources,progress,cancelled)

    private fun exportBoundDocument(receipt: PrivateStageReceipt, target: NewDocumentTarget,
                                    sources: MergeSourceExclusion?, progress: (TransferProgress) -> Unit,
                                    cancelled: () -> Boolean): NewDocumentReceipt {
        if (staging) throw IOException("A staging operation is active")
        staging = true
        try {
            val id = receipt.operationId
            val current = checkpoints.read(id) ?: throw IOException("Missing checkpoint")
            if (current.progress.phase != CopyPhase.VERIFIED || current.revision != 2L ||
                current.evidence != receipt.evidence || current.mergeSourcesSha256 != sources?.commitment)
                throw IOException("Export receipt or source binding mismatch")
            val fingerprint = target.fingerprint
            if (fingerprint.length != 64 || fingerprint.any { it !in '0'..'9' && it !in 'a'..'f' }) {
                throw IOException("Invalid target identity")
            }
            if (sources?.excludes(fingerprint) == true) throw IOException("Target aliases a merge source")
            quota.admitExternalPublication(directory, directory.resolve("$id.checkpoint"))
            val stage = stagePath(id)
            val sourceObservation = observePrivateRegularFile(stage,receipt.evidence.bytes)
            fun checkSource() {
                requireSamePrivateObservation(sourceObservation,
                    observePrivateRegularFile(stage,receipt.evidence.bytes))
            }
            fun checkTarget() {
                if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
                if (target.fingerprint != fingerprint) throw IOException("Target identity changed")
            }
            verifyRetained(id, receipt.evidence, cancelled)
            target.checkEmpty()
            checkTarget()
            checkSource()
            if (checkpoints.beginExternalPublication(id, current.revision, fingerprint, sources?.commitment) == null) {
                throw IOException("Export checkpoint rejected")
            }
            try {
                checkTarget()
                val actual = StagedCopy.verifyObserved({
                    checkSource()
                    Files.newInputStream(stage, LinkOption.NOFOLLOW_LINKS)
                }, {
                    checkTarget()
                    checkSource()
                    target.openOutput()
                }, {
                    checkTarget()
                    checkSource()
                    target.openRead()
                }, receipt.evidence.bytes, receipt.evidence.bytes, progress) {
                    // Reuse the existing bounded copy/readback checkpoints.
                    // An observed identity change fails immediately even if
                    // a later cleanup would restore the previous fingerprint.
                    checkTarget()
                    false
                }
                if (actual != receipt.evidence) throw IOException("Export content differs from receipt")
                target.checkAfter(actual.bytes)
                checkTarget()
                checkSource()
                if (checkpoints.advance(id, 3, CopyEvent.CONFIRM) == null) {
                    throw IOException("Export confirmation rejected")
                }
            } catch (failure: Exception) {
                try {
                    val observed = checkpoints.read(id)
                    if (observed?.progress?.phase == CopyPhase.PUBLISHING &&
                        checkpoints.advance(id, observed.revision, CopyEvent.FAIL) == null) {
                        throw IOException("Export uncertainty checkpoint rejected")
                    }
                } catch (journalFailure: Exception) {
                    failure.addSuppressed(journalFailure)
                }
                throw failure
            }
            return NewDocumentReceipt(id, receipt.evidence, fingerprint)
        } finally {
            staging = false
        }
    }

    /**
     * Read-only check of an observed publication. Does not promote unresolved state
     * or imply current source identity, independent backup, or deletion authority.
     */
    @Synchronized
    fun revalidatePublication(id: UUID, cancelled: () -> Boolean = { false }): PrivatePublicationReceipt {
        if (staging) throw IOException("A staging operation is active")
        staging = true
        try {
            val current = checkpoints.read(id) ?: throw IOException("Missing checkpoint")
            val evidence = current.evidence ?: throw IOException("Missing historical evidence")
            if (current.progress.phase != CopyPhase.COMMITTED || current.externalTargetSha256 != null ||
                evidence.bytes > workspaceBytes) {
                throw IOException("Publication is not eligible for revalidation")
            }
            return PrivatePublicationReceipt(id, verifyPath(publishedPath(id), evidence, cancelled))
        } finally {
            staging = false
        }
    }

    /**
     * Explicitly release only the redundant private staging name after COMMITTED.
     * Fresh target digest, exact receipt and same-file identity are mandatory;
     * preserve the published name and checkpoint even on failure. No external
     * file access or physical durability guarantee. Retry checks the target again.
     * In the trusted single-owner workspace, no callback runs between the final
     * identity check and unlink. This reclaims logical quota, not allocated blocks.
     */
    @Synchronized
    fun releasePublishedStage(receipt: PrivatePublicationReceipt,
                              cancelled: () -> Boolean = { false }): StageDiscardResult {
        if (staging) throw IOException("A staging operation is active")
        staging = true
        try {
            val id = receipt.operationId
            val current = checkpoints.read(id) ?: throw IOException("Missing checkpoint")
            if (current.progress.phase != CopyPhase.COMMITTED || current.revision != 4L ||
                current.externalTargetSha256 != null ||
                current.evidence != receipt.evidence) throw IOException("Publication receipt mismatch")
            val target = publishedPath(id)
            val stage = stagePath(id)
            verifyPath(target, receipt.evidence, cancelled)
            if (Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            if (Files.notExists(stage, LinkOption.NOFOLLOW_LINKS)) {
                return StageDiscardResult.ALREADY_ABSENT
            }
            val stageAttrs = Files.readAttributes(stage, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            val targetAttrs = Files.readAttributes(target, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            if (!stageAttrs.isRegularFile || !targetAttrs.isRegularFile ||
                stageAttrs.size() != receipt.evidence.bytes || targetAttrs.size() != receipt.evidence.bytes ||
                !Files.isSameFile(stage, target)) throw IOException("Redundant stage identity mismatch")
            if (Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            Files.delete(stage)
            return StageDiscardResult.REMOVED
        } finally {
            staging = false
        }
    }

    /**
     * Bounded metadata inventory, even when admission quota is exhausted.
     * Never follows links, reads payloads or reconciles/changes a checkpoint.
     * Unknown, invalid and ineligible entries remain protected.
     */
    @Synchronized
    fun recoveryInventory(cancelled: () -> Boolean = { false }): RecoveryInventory {
        if (staging) throw IOException("A staging operation is active")
        staging = true
        try {
            var count = 0
            var regular = 0
            var bytes = 0L
            val candidates = ArrayList<RecoveryCandidate>()
            val externalReviews = ArrayList<RecoveryCandidate>()
            val journalIds = ArrayList<UUID>()
            Files.newDirectoryStream(directory).use { paths ->
                for (path in paths) {
                    if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
                    if (++count > 4096) throw IOException("Recovery inventory exceeds scan bound")
                    val name = path.fileName.toString()
                    if (name.endsWith(".checkpoint")) {
                        val journalId = try { UUID.fromString(name.removeSuffix(".checkpoint")) }
                            catch (_: IllegalArgumentException) { null }
                        if (journalId != null && name == "$journalId.checkpoint") journalIds.add(journalId)
                    }
                    val attrs = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                    if (!attrs.isRegularFile) continue
                    regular++
                    if (attrs.size() < 0 || attrs.size() > Long.MAX_VALUE - bytes) throw IOException("Inventory overflow")
                    bytes += attrs.size()
                    if (!name.endsWith(".stage")) continue
                    val id = try { UUID.fromString(name.removeSuffix(".stage")) }
                        catch (_: IllegalArgumentException) { continue }
                    if (name != "$id.stage") continue
                    val checkpoint = try { checkpoints.read(id) } catch (_: IOException) { continue }
                    if (checkpoint != null && checkpoint.evidence?.bytes == attrs.size() &&
                        Files.notExists(publishedPath(id), LinkOption.NOFOLLOW_LINKS)) {
                        if (eligibleRecovery(checkpoint)) candidates.add(RecoveryCandidate(checkpoint))
                        else if (eligibleExternalReview(checkpoint)) externalReviews.add(RecoveryCandidate(checkpoint))
                    }
                }
            }
            val actionable = (candidates + externalReviews).mapTo(HashSet()) { it.checkpoint.id }
            val protected = journalIds.filter { it !in actionable }.sortedBy { it.toString() }
            // Bound detail reads and UI rows independently of the inventory cap.
            // Unknown/corrupt records and absent payloads are inspection-only.
            val journalRows = observeProtectedJournals(protected,0,cancelled)
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            return RecoveryInventory(bytes, regular, count - candidates.size,
                candidates.sortedBy { it.checkpoint.id.toString() },
                externalReviews.sortedBy { it.checkpoint.id.toString() },journalRows,protected.size,
                java.util.Collections.unmodifiableList(ArrayList(protected)))
        } finally {
            staging = false
        }
    }

    /** Continue an exact bounded inventory's inspection only. Read current
     * journal/stage observations for these IDs, never grant a mutation or
     * reclassify them into actionable candidates. Refresh for new membership. */
    @Synchronized
    internal fun protectedJournalPage(inventory: RecoveryInventory, offset: Int,
                                      cancelled: () -> Boolean = { false }): List<ProtectedRecoveryJournal> {
        if (staging) throw IOException("A staging operation is active")
        val ids = inventory.protectedJournalIds
        if (ids.size != inventory.protectedJournalCount || ids.size > 4096 ||
            offset < 0 || offset >= ids.size || offset % PROTECTED_JOURNAL_PAGE_SIZE != 0)
            throw IOException("Invalid protected journal page")
        staging = true
        try {
            return observeProtectedJournals(ids,offset,cancelled)
        } finally { staging = false }
    }

    private fun observeProtectedJournals(ids: List<UUID>, offset: Int,
                                         cancelled: () -> Boolean): List<ProtectedRecoveryJournal> {
        val rows = ids.drop(offset).take(PROTECTED_JOURNAL_PAGE_SIZE).map { id ->
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            val checkpoint = try { checkpoints.read(id) } catch (_: IOException) { null }
            val path = stagePath(id)
            val payload = try {
                if (Files.notExists(path,LinkOption.NOFOLLOW_LINKS)) RecoveryPayloadObservation.ABSENT
                else {
                    val attrs = Files.readAttributes(path,BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)
                    if (attrs.isRegularFile && checkpoint?.evidence?.bytes == attrs.size())
                        RecoveryPayloadObservation.PRESENT_UNVERIFIED
                    else RecoveryPayloadObservation.UNKNOWN_OR_INCONSISTENT
                }
            } catch (_: IOException) { RecoveryPayloadObservation.UNKNOWN_OR_INCONSISTENT }
            ProtectedRecoveryJournal(id,checkpoint?.progress?.phase,payload)
        }
        if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        return java.util.Collections.unmodifiableList(rows)
    }

    private fun eligibleExternalReview(value: CopyCheckpoint): Boolean =
        value.externalTargetSha256 != null && value.evidence?.bytes?.let { it <= ExportPolicy.MAX_BYTES } == true &&
            ((value.progress.phase == CopyPhase.PUBLISHING && value.revision == 3L) ||
                (value.progress.phase == CopyPhase.UNRESOLVED && value.revision == 4L))

    /** Compare an explicitly reselected original external target to the exact
     * historical checkpoint. Verify retained stage first; no output factory,
     * checkpoint transition, retry, deletion, or durability inference. */
    @Synchronized
    internal fun reviewExternalRecovery(candidate: RecoveryCandidate, fingerprint: String,
                                         open: () -> InputStream, cancelled: () -> Boolean,
                                         checkAccess: () -> Unit): Boolean {
        if (staging) throw IOException("A staging operation is active")
        staging = true
        val buffer = ByteArray(64*1024)
        try {
            val current = checkpoints.read(candidate.checkpoint.id)
                ?: throw IOException("Missing recovery checkpoint")
            if (current != candidate.checkpoint || !eligibleExternalReview(current) ||
                fingerprint != current.externalTargetSha256 ||
                !Files.notExists(publishedPath(current.id),LinkOption.NOFOLLOW_LINKS))
                throw IOException("Recovery target or checkpoint changed")
            val evidence = requireNotNull(current.evidence)
            fun check() {
                if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
                checkAccess()
                if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            }
            check()
            verifyRetained(current.id,evidence,cancelled)
            check()
            // Check actual external reads, not just descriptor admission and
            // final comparison. A detected grant loss aborts this observation
            // even when access returns during stream cleanup.
            val actual = StagedCopy.hashBounded(open,ExportPolicy.MAX_BYTES,buffer) {
                check()
                false
            }
            check()
            if (checkpoints.read(current.id) != current) throw IOException("Recovery checkpoint changed")
            check()
            return actual == evidence
        } finally {
            buffer.fill(0)
            staging = false
        }
    }

    /** Fresh independent private copy of an explicitly reviewed uncertain
     * export. Never rearm the old operation or drop a prior source-set
     * commitment whose identities cannot be reconstructed. The new stage's
     * journal binds the old target exclusion before any external publication.
     * This is an exact canonical URI exclusion, not physical alias detection. */
    @Synchronized
    internal fun cloneInterruptedExport(candidate: RecoveryCandidate,newId: UUID,
                                        cancelled: () -> Boolean): Pair<PrivateStageReceipt,MergeSourceExclusion> {
        val (receipt,exclusion) = cloneRecoveryStage(candidate,newId,true,cancelled)
        return receipt to requireNotNull(exclusion)
    }

    /** Restore retained terminal private bytes as a separate new operation.
     * The old checkpoint and payload remain unchanged. No old target replay,
     * undelete, original-name restoration or provider trash authority. */
    @Synchronized
    internal fun cloneRetainedRecovery(candidate: RecoveryCandidate,newId: UUID,
                                       cancelled: () -> Boolean): Pair<PrivateStageReceipt,MergeSourceExclusion?> =
        cloneRecoveryStage(candidate,newId,false,cancelled)

    private fun cloneRecoveryStage(candidate: RecoveryCandidate,newId: UUID,interrupted: Boolean,
                                   cancelled: () -> Boolean): Pair<PrivateStageReceipt,MergeSourceExclusion?> {
        if (staging) throw IOException("A staging operation is active")
        staging = true
        try {
            val current = checkpoints.read(candidate.checkpoint.id)
                ?: throw IOException("Missing recovery checkpoint")
            val admitted = if (interrupted) eligibleExternalReview(current)
                else eligibleRecovery(current) && current.progress.phase in setOf(CopyPhase.CANCELLED,CopyPhase.COMMITTED)
            if (current != candidate.checkpoint || newId == current.id ||
                !admitted || current.mergeSourcesSha256 != null ||
                !Files.notExists(publishedPath(current.id),LinkOption.NOFOLLOW_LINKS))
                throw IOException("Recovery copy unavailable")
            val evidence = requireNotNull(current.evidence)
            val exclusion = current.externalTargetSha256?.let { MergeSourceExclusion.forRecoveryTarget(it) }
            val source = stagePath(current.id)
            val observed = observePrivateRegularFile(source,evidence.bytes)
            val receipt = stageOwned(newId,ExportPolicy.MAX_BYTES,evidence.bytes,cancelled,{},
                { consume ->
                    consume({ Files.newInputStream(source,LinkOption.NOFOLLOW_LINKS) },cancelled,evidence.bytes)
                    requireSamePrivateObservation(observed,observePrivateRegularFile(source,evidence.bytes))
                    requireNoPrivatePublication(current.id)
                    if (checkpoints.read(current.id) != current) throw IOException("Recovery checkpoint changed")
                },evidence,mergeSourcesSha256=exclusion?.commitment)
            return receipt to exclusion
        } finally { staging = false }
    }

    private fun eligibleRecovery(value: CopyCheckpoint): Boolean =
        value.evidence != null && when (value.progress.phase) {
            CopyPhase.VERIFIED -> value.revision == 2L && value.externalTargetSha256 == null
            CopyPhase.CANCELLED -> value.revision == 3L && value.externalTargetSha256 == null
            CopyPhase.COMMITTED -> value.revision == 4L && value.externalTargetSha256 != null
            else -> false
        }

    /**
     * Explicit disposal of a private recovery copy, not proof of source/target
     * retention. A committed external record is historical only. User must accept
     * losing this recovery copy. Preserve checkpoint and never touch provider URIs.
     * Snapshot must still match and digest must pass. No uncertain/partial cleanup.
     */
    @Synchronized
    fun discardRecovery(candidate: RecoveryCandidate,
                        cancelled: () -> Boolean = { false }): StageDiscardResult {
        if (staging) throw IOException("A staging operation is active")
        staging = true
        try {
            val expected = candidate.checkpoint
            val current = checkpoints.read(expected.id) ?: throw IOException("Missing recovery checkpoint")
            if (current != expected || !eligibleRecovery(current)) throw IOException("Recovery selection changed")
            val id = current.id
            val evidence = requireNotNull(current.evidence)
            requireNoPrivatePublication(id)
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            val path = stagePath(id)
            if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
                if (current.progress.phase != CopyPhase.VERIFIED) return StageDiscardResult.ALREADY_ABSENT
                throw IOException("Verified recovery copy missing")
            }
            val observed = observePrivateRegularFile(path,evidence.bytes)
            verifyRetained(id, evidence, cancelled)
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            requireSamePrivateObservation(observed,observePrivateRegularFile(path,evidence.bytes))
            if (current.progress.phase == CopyPhase.VERIFIED &&
                checkpoints.advance(id, current.revision, CopyEvent.CANCEL) == null) {
                throw IOException("Recovery cancellation checkpoint rejected")
            }
            // Cancellation after the durable tombstone must retain the payload
            // for explicit reselection. It is not a successful removal.
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            unlinkObservedStage(id,evidence,observed)
            return StageDiscardResult.REMOVED
        } finally {
            staging = false
        }
    }

    /**
     * Read-only peer transfer of one verified app-private snapshot. No network
     * implementation, external publication, checkpoint transition or arbitrary path.
     * Sink is trusted, synchronous and non-reentrant; it must not modify the workspace.
     * Its owner closes the channel and handles remote receipt/failure. Revocation is
     * cooperative here; the transport must interrupt blocked writes independently.
     */
    @Synchronized
    internal fun streamToPeer(receipt: PrivateStageReceipt, lease: PeerReadGrant.ReadLease,
                              output: OutputStream, cancelled: () -> Boolean = { false }) =
        streamToPeerAndConfirm(receipt,lease,output,cancelled) {}

    /** Trusted bounded confirmation runs under the same lease, after readback.
     * It must not reenter the workspace or start another transfer.
     */
    @Synchronized
    internal fun streamToPeerAndConfirm(receipt: PrivateStageReceipt, lease: PeerReadGrant.ReadLease,
                                        output: OutputStream, cancelled: () -> Boolean,
                                        beforeBody: () -> Unit = {},
                                        confirm: () -> Unit) =
        streamToPeerObserved(receipt,lease,output,cancelled,{},beforeBody,confirm)

    /** Same authorization and evidence boundaries as the ordinary sender.
     * Progress is a trusted synchronous observer of body bytes only. */
    @Synchronized
    internal fun streamToPeerObserved(receipt: PrivateStageReceipt, lease: PeerReadGrant.ReadLease,
                                       output: OutputStream, cancelled: () -> Boolean,
                                       progress: (TransferProgress) -> Unit,
                                       beforeBody: () -> Unit, confirm: () -> Unit) {
        if (staging) throw IOException("A staging operation is active")
        val scope = PeerReadGrant.Scope(receipt.operationId, receipt.evidence.bytes, receipt.evidence.sha256)
        if (!lease.claim(scope,this)) throw IOException("Peer read not authorized")
        staging = true
        try {
            fun stopped() = !lease.isActive() || cancelled()
            val id = receipt.operationId
            val current = checkpoints.read(id) ?: throw IOException("Missing checkpoint")
            if (current.progress.phase != CopyPhase.VERIFIED || current.revision != 2L ||
                current.evidence != receipt.evidence || receipt.evidence.bytes > PeerReadGrant.MAX_BYTES)
                throw IOException("Peer stage receipt mismatch")
            verifyRetained(id, receipt.evidence, ::stopped)
            if (stopped() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            // Trusted bounded offer/ready exchange, only after local verification.
            beforeBody()
            if (stopped() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            StagedCopy.streamExactObserved({
                Files.newInputStream(stagePath(id), LinkOption.NOFOLLOW_LINKS)
            }, output, receipt.evidence, ::stopped, progress)
            verifyRetained(id, receipt.evidence, ::stopped)
            if (stopped() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            confirm()
            if (cancelled() || Thread.currentThread().isInterrupted || !lease.finish()) throw StagedCopy.Cancelled()
        } finally {
            lease.release()
            staging = false
        }
    }

    /** Index an exact verified private copy, not the provider's live archive.
     * Serialize with all workspace mutations and revalidate bytes on both sides.
     * No new files, checkpoint transition or extraction.
     */
    @Synchronized
    internal fun inspectZip(receipt: PrivateStageReceipt,
                            cancelled: () -> Boolean = { false }): List<ZipMember> {
        if (staging) throw IOException("A staging operation is active")
        staging = true
        try {
            val id = receipt.operationId
            val current = checkpoints.read(id) ?: throw IOException("Missing checkpoint")
            if (current.progress.phase != CopyPhase.VERIFIED || current.revision != 2L ||
                current.evidence != receipt.evidence || receipt.evidence.bytes > ZipMetadataIndex.MAX_ARCHIVE)
                throw IOException("ZIP stage receipt mismatch")
            verifyRetained(id, receipt.evidence, cancelled)
            val members = ZipMetadataIndex.readPrivate(stagePath(id), cancelled)
            verifyRetained(id, receipt.evidence, cancelled)
            return members
        } finally {
            staging = false
        }
    }

    private fun verifyRetained(id: UUID, evidence: StagedCopyEvidence,
                               cancelled: () -> Boolean): StagedCopyEvidence =
        verifyPath(stagePath(id), evidence, cancelled)

    private fun verifyPath(path: Path, evidence: StagedCopyEvidence,
                           cancelled: () -> Boolean, progress: ((TransferProgress) -> Unit)? = null): StagedCopyEvidence {
        var before: BasicFileAttributes? = null
        val verified = StagedCopy.revalidateObserved({
            before = observePrivateRegularFile(path,evidence.bytes)
            Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)
        }, evidence, cancelled, progress)
        if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        requireSamePrivateObservation(requireNotNull(before),observePrivateRegularFile(path,evidence.bytes))
        return verified
    }

    /** Local app-owned regular files only. fileKey is optional; metadata
     * agreement and a digest do not prove atomic identity or future retention.
     * No inferred equivalence with SAF or MediaStore IDs. */
    private fun observePrivateRegularFile(path: Path,expectedBytes: Long? = null): BasicFileAttributes {
        val attrs = Files.readAttributes(path,BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)
        if (!attrs.isRegularFile || (expectedBytes != null && attrs.size() != expectedBytes))
            throw IOException("Invalid private file observation")
        return attrs
    }

    private fun requireSamePrivateObservation(before: BasicFileAttributes,after: BasicFileAttributes) {
        if (before.fileKey() != after.fileKey() || before.size() != after.size() ||
            before.creationTime() != after.creationTime() ||
            before.lastModifiedTime() != after.lastModifiedTime())
            throw IOException("Private file changed during observation")
    }

    private fun requireNoPrivatePublication(id: UUID) {
        if (!Files.notExists(publishedPath(id),LinkOption.NOFOLLOW_LINKS))
            throw IOException("Private publication may exist")
    }

    /** Shared final unlink guard for both explicitly authorized private
     * disposal routes. No caller callback after this final observation.
     * Still requires the dedicated single-owner workspace. */
    private fun unlinkObservedStage(id: UUID,evidence: StagedCopyEvidence,
                                    observed: BasicFileAttributes) {
        requireNoPrivatePublication(id)
        val path = stagePath(id)
        requireSamePrivateObservation(observed,observePrivateRegularFile(path,evidence.bytes))
        if (Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        Files.delete(path)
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
