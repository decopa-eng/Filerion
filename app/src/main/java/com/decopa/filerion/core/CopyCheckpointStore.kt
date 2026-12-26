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

data class CopyCheckpoint(val id: UUID, val revision: Long, val progress: CopyProgress) {
    init { require(revision in 0..4) }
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
        if (fields.size != 4 || fields[0] != "1" || fields[1] != id.toString()) {
            throw IOException("Invalid checkpoint format or identity")
        }
        val revision = fields[2].toLongOrNull() ?: throw IOException("Invalid revision")
        val phase = CopyPhase.entries.firstOrNull { it.name == fields[3] }
            ?: throw IOException("Unknown checkpoint phase")
        val value = try { CopyCheckpoint(id, revision, CopyProgress(phase)) }
        catch (e: IllegalArgumentException) { throw IOException("Invalid checkpoint revision", e) }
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
        if (current.revision != expectedRevision) return null
        val next = current.progress.advance(event) ?: return null
        return persist(CopyCheckpoint(id, current.revision + 1, next))
    }

    private fun validRevision(phase: CopyPhase, revision: Long): Boolean = when (phase) {
        CopyPhase.PLANNED -> revision == 0L
        CopyPhase.STAGING -> revision == 1L
        CopyPhase.VERIFIED -> revision == 2L
        CopyPhase.PUBLISHING -> revision == 3L
        CopyPhase.COMMITTED, CopyPhase.UNRESOLVED -> revision == 4L
        CopyPhase.CANCELLED, CopyPhase.FAILED -> revision in 1L..3L
    }

    private fun encode(value: CopyCheckpoint): ByteArray =
        "1|${value.id}|${value.revision}|${value.progress.phase.name}".toByteArray(Charsets.UTF_8)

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
