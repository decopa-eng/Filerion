package com.decopa.filerion.core

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.util.UUID

/** Bounded, redacted history for foreground batch preparation. Records are
 * not executable intents, grant receipts or proof of current file availability.
 * One process-wide owner; no restart scheduling or reconstruction of a plan. */
internal class BatchRunHistory(private val directory: Path) {
    enum class Phase { RUNNING, PAUSED, FINISHED, STOPPED, STALE, CANCELLED, FAILED }
    data class Record(val id: UUID,val items: List<UUID>,val phase: Phase,val revision: Long = 0)
    data class Item(val id: UUID,val phase: CopyPhase?)
    data class Row(val id: UUID,val phase: Phase?,val items: List<Item>)
    data class Review(val rows: List<Row>,val complete: Boolean)

    private fun reject(): Nothing = throw IOException("Batch history unavailable")
    private fun path(id: UUID) = directory.resolve("$id.batch")
    private fun encode(r: Record): ByteArray {
        if (r.items.size !in 1..BatchStagePlan.MAX_ITEMS || r.id in r.items ||
            r.items.toSet().size != r.items.size || r.revision < 0 ||
            (r.revision == 0L && r.phase != Phase.RUNNING)) reject()
        val body = "1|${r.id}|${r.phase.name}|${r.revision}|${r.items.joinToString(",")}"
        return (body+"|"+MergeSourceExclusion.fingerprint(body)).toByteArray(Charsets.UTF_8)
    }
    private fun read(id: UUID): Record? {
        val file = path(id)
        if (Files.notExists(file,NOFOLLOW_LINKS)) return null
        if (!Files.isRegularFile(file,NOFOLLOW_LINKS)) reject()
        val buffer = ByteBuffer.allocate(MAX_BYTES+1)
        FileChannel.open(file,READ,NOFOLLOW_LINKS).use { c ->
            while (buffer.hasRemaining()) {
                val n = c.read(buffer)
                if (n < 0) break
                if (n == 0) reject()
            }
        }
        if (buffer.position() > MAX_BYTES) reject()
        val bytes = buffer.array().copyOf(buffer.position())
        val f = bytes.toString(Charsets.UTF_8).split('|')
        if (f.size != 6 || f[0] != "1" || f[1] != id.toString()) reject()
        val phase = Phase.entries.firstOrNull { it.name == f[2] } ?: reject()
        val revision = f[3].toLongOrNull() ?: reject()
        val ids = try { f[4].split(',').map(UUID::fromString) }
            catch (_: IllegalArgumentException) { reject() }
        val result = Record(id,java.util.Collections.unmodifiableList(ids),phase,revision)
        if (!encode(result).contentEquals(bytes)) reject()
        return result
    }

    @Synchronized fun begin(id: UUID,items: List<UUID>): Record {
        val record = Record(id,java.util.Collections.unmodifiableList(ArrayList(items)),Phase.RUNNING)
        val bytes = encode(record)
        Files.createDirectories(directory)
        if (!Files.isDirectory(directory,NOFOLLOW_LINKS)) reject()
        var count = 0
        Files.newDirectoryStream(directory).use { entries ->
            for (entry in entries) {
                if (++count >= MAX_RUNS || !Files.isRegularFile(entry,NOFOLLOW_LINKS) ||
                    Files.size(entry) > MAX_BYTES) reject()
                val name = entry.fileName.toString()
                val existing = try { UUID.fromString(name.removeSuffix(".batch")) }
                    catch (_: IllegalArgumentException) { reject() }
                if (name != "$existing.batch") reject()
            }
        }
        FileChannel.open(path(id),CREATE_NEW,WRITE,NOFOLLOW_LINKS).use { write(it,bytes) }
        if (read(id) != record) reject()
        return record
    }

    @Synchronized fun transition(expected: Record,next: Phase): Record {
        if (!Files.isDirectory(directory,NOFOLLOW_LINKS) || read(expected.id) != expected) reject()
        val allowed = when (expected.phase) {
            Phase.RUNNING -> next in setOf(Phase.PAUSED,Phase.FINISHED,Phase.CANCELLED,Phase.FAILED)
            Phase.PAUSED -> next in setOf(Phase.RUNNING,Phase.STOPPED,Phase.STALE)
            else -> false
        }
        if (!allowed || expected.revision == Long.MAX_VALUE) reject()
        val record = expected.copy(phase=next,revision=expected.revision+1)
        val temp = Files.createTempFile(directory,".batch-",".tmp")
        try {
            FileChannel.open(temp,WRITE,NOFOLLOW_LINKS).use { write(it,encode(record)) }
            Files.move(temp,path(expected.id),ATOMIC_MOVE,REPLACE_EXISTING)
            if (read(expected.id) != record) reject()
            return record
        } finally { Files.deleteIfExists(temp) }
    }

    private fun write(channel: FileChannel,bytes: ByteArray) {
        val buffer = ByteBuffer.wrap(bytes)
        while (buffer.hasRemaining()) if (channel.write(buffer) <= 0) reject()
        channel.force(true)
    }

    /** Read historical records only; absent item checkpoints are unknown,
     * not proof of no effect. No data streams, no repair, no directory creation. */
    @Synchronized fun inspect(cancelled: () -> Boolean,checkpoint: (UUID) -> CopyCheckpoint?): Review {
        fun check() { if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled() }
        check()
        if (Files.notExists(directory,NOFOLLOW_LINKS)) return Review(emptyList(),true)
        if (!Files.isDirectory(directory,NOFOLLOW_LINKS)) return Review(emptyList(),false)
        val ids = ArrayList<UUID>()
        var complete = true
        var count = 0
        Files.newDirectoryStream(directory).use { entries ->
            for (entry in entries) {
                check()
                if (++count > MAX_RUNS) { complete = false; break }
                val name = entry.fileName.toString()
                val id = try { UUID.fromString(name.removeSuffix(".batch")) }
                    catch (_: IllegalArgumentException) { null }
                if (id == null || name != "$id.batch") complete = false else ids.add(id)
            }
        }
        val rows = ids.sortedBy { it.toString() }.map { id ->
            check()
            val record = try { read(id) } catch (_: IOException) { null }
            val items = record?.items?.map { item ->
                check()
                val observed = try { checkpoint(item) } catch (_: IOException) { null }
                Item(item,observed?.takeIf { it.id == item }?.progress?.phase)
            } ?: emptyList()
            Row(id,record?.phase,java.util.Collections.unmodifiableList(items))
        }
        check()
        return Review(java.util.Collections.unmodifiableList(rows),complete)
    }

    companion object {
        const val MAX_RUNS = 128
        const val MAX_BYTES = 1536
    }
}
