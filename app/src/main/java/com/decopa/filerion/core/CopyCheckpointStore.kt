package com.decopa.filerion.core

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.UUID

data class CopyCheckpoint(val id: UUID, val revision: Long, val progress: CopyProgress,
                          val evidence: StagedCopyEvidence? = null,
                          val externalTargetSha256: String? = null,
                          val mergeSourcesSha256: String? = null) {
    init {
        require(revision in 0..4)
        require(mergeSourcesSha256 == null || (evidence != null && evidence.bytes <= 32L * 1024 * 1024 &&
            MergeSourceExclusion.validFingerprint(mergeSourcesSha256) &&
            (progress.phase !in setOf(CopyPhase.PUBLISHING, CopyPhase.COMMITTED, CopyPhase.UNRESOLVED) ||
                externalTargetSha256 != null)))
        require(externalTargetSha256 == null || (evidence != null &&
            progress.phase in setOf(CopyPhase.PUBLISHING, CopyPhase.COMMITTED, CopyPhase.UNRESOLVED) &&
            externalTargetSha256.length == 64 && externalTargetSha256.all { it in '0'..'9' || it in 'a'..'f' }))
        require(evidence == null || (revision >= 2 && when (progress.phase) {
            CopyPhase.VERIFIED, CopyPhase.PUBLISHING, CopyPhase.COMMITTED, CopyPhase.UNRESOLVED -> true
            CopyPhase.CANCELLED, CopyPhase.FAILED -> revision == 3L
            else -> false
        }))
    }
}

/**
 * Small single-owner checkpoint store for an app-private directory. No user-file access.
 * Atomic replacement is required, never silently downgraded. File contents are forced
 * before publication; directory durability and device/power-loss behavior are not yet
 * qualified. On I/O failure callers must read/reconcile, not blindly retry an effect.
 * Do not use multiple instances/processes for the same directory.
 */
class CopyCheckpointStore(private val directory: Path) {
    init {
        Files.createDirectories(directory)
        require(Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
    }

    private fun target(id: UUID): Path = directory.resolve("$id.checkpoint")

    @Synchronized
    fun read(id: UUID): CopyCheckpoint? {
        val path = target(id)
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) return null
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw IOException("Invalid checkpoint entry")
        val bytes = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS).use { input ->
            val buffer = ByteArray(257)
            var count = 0
            while (count < buffer.size) {
                val n = input.read(buffer, count, buffer.size - count)
                if (n < 0) break
                if (n == 0) throw IOException("Incomplete checkpoint read")
                count += n
            }
            if (count > 256) throw IOException("Checkpoint exceeds limit")
            buffer.copyOf(count)
        }
        val fields = bytes.toString(Charsets.UTF_8).split('|')
        val legacy = fields.size == 4 && fields[0] == "1"
        val withEvidence = fields.size == 6 && fields[0] == "2"
        val withExternal = fields.size == 7 && fields[0] == "3"
        val withMerge = fields.size == 8 && fields[0] == "4"
        if ((!legacy && !withEvidence && !withExternal && !withMerge) || fields[1] != id.toString()) {
            throw IOException("Invalid checkpoint format or identity")
        }
        val revision = fields[2].toLongOrNull() ?: throw IOException("Invalid revision")
        val phase = CopyPhase.entries.firstOrNull { it.name == fields[3] }
            ?: throw IOException("Unknown checkpoint phase")
        val value = try {
            val evidence = if (withEvidence || withExternal || withMerge) {
                val size = fields[4].toLongOrNull() ?: throw IOException("Invalid evidence size")
                StagedCopyEvidence(size, fields[5])
            } else null
            CopyCheckpoint(id, revision, CopyProgress(phase), evidence,
                if (withExternal || (withMerge && fields[6] != "-")) fields[6] else null,
                if (withMerge) fields[7] else null)
        } catch (e: IllegalArgumentException) {
            throw IOException("Invalid checkpoint evidence or revision", e)
        }
        if (!validRevision(phase, revision) || !encode(value).contentEquals(bytes)) {
            throw IOException("Noncanonical or inconsistent checkpoint")
        }
        return value
    }

    @Synchronized
    fun begin(id: UUID): CopyCheckpoint? {
        if (read(id) != null) return null
        return persist(CopyCheckpoint(id, 0, CopyProgress()))
    }

    @Synchronized
    fun advance(id: UUID, expectedRevision: Long, event: CopyEvent): CopyCheckpoint? {
        val current = read(id) ?: return null
        if (current.revision != expectedRevision ||
            (current.mergeSourcesSha256 != null && event == CopyEvent.BEGIN_PUBLISH)) return null
        val next = current.progress.advance(event) ?: return null
        return persist(CopyCheckpoint(id, current.revision + 1, next, current.evidence, current.externalTargetSha256, current.mergeSourcesSha256))
    }

    /** Atomically attach historical content evidence to the verified transition. */
    @Synchronized
    fun recordVerified(id: UUID, expectedRevision: Long, evidence: StagedCopyEvidence,
                       mergeSourcesSha256: String? = null): CopyCheckpoint? {
        val current = read(id) ?: return null
        if (current.revision != expectedRevision || current.progress.phase != CopyPhase.STAGING) return null
        val next = current.progress.advance(CopyEvent.VERIFY) ?: return null
        return persist(CopyCheckpoint(id, current.revision + 1, next, evidence, mergeSourcesSha256 = mergeSourcesSha256))
    }

    /** Bind the exact external target fingerprint before any output stream is opened. */
    @Synchronized
    internal fun beginExternalPublication(id: UUID, expectedRevision: Long, targetSha256: String,
                                          mergeSourcesSha256: String? = null): CopyCheckpoint? {
        val current = read(id) ?: return null
        if (current.revision != expectedRevision || current.progress.phase != CopyPhase.VERIFIED ||
            current.evidence == null || current.externalTargetSha256 != null ||
            current.mergeSourcesSha256 != mergeSourcesSha256) return null
        val next = current.progress.advance(CopyEvent.BEGIN_PUBLISH) ?: return null
        return persist(CopyCheckpoint(id, current.revision + 1, next, current.evidence, targetSha256, current.mergeSourcesSha256))
    }

    private fun validRevision(phase: CopyPhase, revision: Long): Boolean = when (phase) {
        CopyPhase.PLANNED -> revision == 0L
        CopyPhase.STAGING -> revision == 1L
        CopyPhase.VERIFIED -> revision == 2L
        CopyPhase.PUBLISHING -> revision == 3L
        CopyPhase.COMMITTED, CopyPhase.UNRESOLVED -> revision == 4L
        CopyPhase.CANCELLED, CopyPhase.FAILED -> revision in 1L..3L
    }

    private fun encode(value: CopyCheckpoint): ByteArray {
        val common = "${value.id}|${value.revision}|${value.progress.phase.name}"
        val evidence = value.evidence
        val record = when {
            evidence == null -> "1|$common"
            value.mergeSourcesSha256 != null -> "4|$common|${evidence.bytes}|${evidence.sha256}|${value.externalTargetSha256 ?: "-"}|${value.mergeSourcesSha256}"
            value.externalTargetSha256 != null -> "3|$common|${evidence.bytes}|${evidence.sha256}|${value.externalTargetSha256}"
            else -> "2|$common|${evidence.bytes}|${evidence.sha256}"
        }
        return record.toByteArray(Charsets.UTF_8)
    }

    private fun persist(value: CopyCheckpoint): CopyCheckpoint {
        val path = target(value.id)
        val temp = Files.createTempFile(directory, ".checkpoint-", ".tmp")
        try {
            FileChannel.open(temp, StandardOpenOption.WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(encode(value))
                while (buffer.hasRemaining()) {
                    if (channel.write(buffer) <= 0) throw IOException("Incomplete checkpoint write")
                }
                channel.force(true)
            }
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            if (read(value.id) != value) throw IOException("Checkpoint readback mismatch")
            return value
        } finally {
            Files.deleteIfExists(temp)
        }
    }
}
