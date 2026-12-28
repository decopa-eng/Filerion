package com.decopa.filerion.core

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.*
import java.security.MessageDigest
import java.util.Collections
import java.util.UUID

/** Local observation index, not a cloud cursor/token store or mutation journal.
 * UUIDs are local references established by a future provider adapter.
 * A removed observation never grants deletion of a file. */
internal class SyncCheckpointStore(private val directory: Path, private val scope: UUID) {
    enum class Presence { PRESENT, REPORTED_REMOVED, UNKNOWN }
    data class Observation(val id: UUID, val version: UUID?, val presence: Presence) {
        init { require((presence == Presence.UNKNOWN) == (version == null)) }
    }
    data class Checkpoint(val scope: UUID, val epoch: UUID, val revision: Long, val cursor: UUID?) {
        init { require(revision > 0) }
    }
    class State internal constructor(val checkpoint: Checkpoint, val complete: Boolean,
                                     rows: List<Observation>) {
        val rows: List<Observation> = Collections.unmodifiableList(ArrayList(rows))
    }

    private val target = directory.resolve("$scope.sync")
    private val pending = directory.resolve("$scope.pending")
    private fun rejected(): Nothing = throw IOException("Sync checkpoint unavailable")
    private fun check(cancelled: () -> Boolean) {
        if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
    }
    private fun requireDirectory() {
        if (!Files.isDirectory(directory,NOFOLLOW_LINKS)) rejected()
    }
    private fun index(rows: List<Observation>): LinkedHashMap<UUID,Observation> {
        if (rows.size > SyncPreview.MAX_ITEMS) rejected()
        val result = LinkedHashMap<UUID,Observation>()
        for (row in rows) if (result.put(row.id,row) != null) rejected()
        return result
    }
    private fun next(previous: Checkpoint): Long {
        if (previous.revision == Long.MAX_VALUE) rejected()
        return previous.revision + 1
    }

    /** Trusted pre-existing private directory, one store/writer per scope.
     * Never auto-reconcile a leftover pending file or infer freshness from it. */
    @Synchronized
    fun read(): State? {
        requireDirectory()
        if (!Files.notExists(pending,NOFOLLOW_LINKS)) rejected()
        if (Files.notExists(target,NOFOLLOW_LINKS)) return null
        return decode(readBytes(target))
    }

    private fun expected(checkpoint: Checkpoint): State {
        if (checkpoint.scope != scope) rejected()
        val current = read() ?: rejected()
        if (current.checkpoint != checkpoint) rejected()
        return current
    }

    /** Initial complete scan, or explicit complete reconciliation after reset.
     * Missing prior objects stay UNKNOWN, never silently disappear.
     * Caller must establish actual scan completeness and permission. */
    @Synchronized
    fun reconcile(prior: Checkpoint?, epoch: UUID, cursor: UUID,
                  rows: List<Observation>, cancelled: () -> Boolean = { false }): State {
        check(cancelled)
        val current = if (prior == null) {
            if (read() != null) rejected()
            null
        } else expected(prior)
        if (current != null && (current.checkpoint.cursor != null ||
                    current.checkpoint.epoch != epoch || current.complete)) rejected()
        val observed = index(rows)
        if (observed.values.any { it.presence != Presence.PRESENT }) rejected()
        current?.rows?.forEach {
            if (!observed.containsKey(it.id))
                observed[it.id] = Observation(it.id,null,Presence.UNKNOWN)
        }
        if (observed.size > SyncPreview.MAX_ITEMS) rejected()
        return publish(State(Checkpoint(scope,epoch,
            if (prior == null) 1L else next(prior),cursor),true,observed.values.toList()),cancelled)
    }

    /** Consume exactly the expected local page checkpoint. A nonterminal
     * page marks coverage incomplete; absence changes nothing. The next
     * cursor is a fresh local reference, not the provider's opaque token. */
    @Synchronized
    fun apply(prior: Checkpoint, cursor: UUID, terminal: Boolean,
              changes: List<Observation>, cancelled: () -> Boolean = { false }): State {
        check(cancelled)
        val current = expected(prior)
        if (prior.cursor == null || prior.cursor == cursor) rejected()
        val updated = index(current.rows)
        val page = index(changes)
        for ((id,row) in page) {
            check(cancelled)
            if (row.presence == Presence.UNKNOWN) rejected()
            val old = updated[id]
            if (old != null && old.version == row.version && old != row) rejected()
            updated[id] = row
        }
        if (updated.size > SyncPreview.MAX_ITEMS) rejected()
        return publish(State(Checkpoint(scope,prior.epoch,next(prior),cursor),
            terminal,updated.values.toList()),cancelled)
    }

    /** Reset is not an empty authoritative listing. Keep identities, mark
     * evidence unknown, invalidate the old epoch and all old page handles. */
    @Synchronized
    fun reset(prior: Checkpoint, epoch: UUID,
              cancelled: () -> Boolean = { false }): State {
        check(cancelled)
        val current = expected(prior)
        if (epoch == prior.epoch) rejected()
        return publish(State(Checkpoint(scope,epoch,next(prior),null),false,
            current.rows.map { Observation(it.id,null,Presence.UNKNOWN) }),cancelled)
    }

    private fun readBytes(path: Path): ByteArray {
        if (!Files.isRegularFile(path,NOFOLLOW_LINKS)) rejected()
        val buffer = ByteBuffer.allocate(MAX_BYTES + 1)
        FileChannel.open(path,READ,NOFOLLOW_LINKS).use { channel ->
            while (buffer.hasRemaining()) {
                val n = channel.read(buffer)
                if (n < 0) break
                if (n == 0) rejected()
            }
        }
        if (buffer.position() > MAX_BYTES) rejected()
        return buffer.array().copyOf(buffer.position())
    }

    private fun putId(buffer: ByteBuffer, id: UUID) {
        buffer.putLong(id.mostSignificantBits).putLong(id.leastSignificantBits)
    }
    private fun getId(buffer: ByteBuffer) = UUID(buffer.long,buffer.long)
    private fun putOptional(buffer: ByteBuffer, id: UUID?) {
        buffer.put(if (id == null) 0.toByte() else 1.toByte())
        putId(buffer,id ?: ZERO)
    }
    private fun getOptional(buffer: ByteBuffer): UUID? {
        val flag = buffer.get().toInt()
        val id = getId(buffer)
        return when (flag) { 0 -> if (id == ZERO) null else rejected(); 1 -> id; else -> rejected() }
    }
    private fun digest(bytes: ByteArray, length: Int): ByteArray =
        MessageDigest.getInstance("SHA-256").apply { update(bytes,0,length) }.digest()

    private fun encode(state: State): ByteArray {
        val rows = index(state.rows).values.sortedBy { it.id }
        val buffer = ByteBuffer.allocate(HEADER + rows.size * ROW + HASH)
        buffer.putInt(MAGIC).put(1.toByte())
        putId(buffer,state.checkpoint.scope)
        putId(buffer,state.checkpoint.epoch)
        buffer.putLong(state.checkpoint.revision)
        putOptional(buffer,state.checkpoint.cursor)
        buffer.put(if (state.complete) 1.toByte() else 0.toByte())
        buffer.putInt(rows.size)
        for (row in rows) {
            putId(buffer,row.id)
            putOptional(buffer,row.version)
            buffer.put(row.presence.ordinal.toByte())
        }
        buffer.put(digest(buffer.array(),buffer.position()))
        return buffer.array()
    }

    /** Unkeyed checksum detects accidental damage, not a malicious writer,
     * rollback, or power-loss durability. Strict canonical encoding. */
    private fun decode(bytes: ByteArray): State {
        try {
            if (bytes.size !in (HEADER+HASH)..MAX_BYTES ||
                !MessageDigest.isEqual(digest(bytes,bytes.size-HASH),
                    bytes.copyOfRange(bytes.size-HASH,bytes.size))) rejected()
            val buffer = ByteBuffer.wrap(bytes)
            if (buffer.int != MAGIC || buffer.get().toInt() != 1 || getId(buffer) != scope) rejected()
            val epoch = getId(buffer)
            val revision = buffer.long
            val cursor = getOptional(buffer)
            val complete = when (buffer.get().toInt()) { 0 -> false; 1 -> true; else -> rejected() }
            if (complete && cursor == null) rejected()
            val count = buffer.int
            if (count !in 0..SyncPreview.MAX_ITEMS || bytes.size != HEADER+count*ROW+HASH) rejected()
            val rows = ArrayList<Observation>(count)
            repeat(count) {
                val id = getId(buffer)
                val version = getOptional(buffer)
                val presence = Presence.entries.getOrNull(buffer.get().toInt()) ?: rejected()
                if (rows.lastOrNull()?.let { it.id >= id } == true) rejected()
                if (cursor == null && presence != Presence.UNKNOWN) rejected()
                rows.add(Observation(id,version,presence))
            }
            return State(Checkpoint(scope,epoch,revision,cursor),complete,rows)
        } catch (_: RuntimeException) { rejected() }
    }

    /** Whole state and cursor published together by same-directory atomic
     * replacement. No copy fallback. Force file, not directory; process or
     * power failure after move may be uncertain. Preserve pending on failure. */
    private fun publish(state: State, cancelled: () -> Boolean): State {
        check(cancelled)
        val bytes = encode(state)
        FileChannel.open(pending,CREATE_NEW,WRITE,NOFOLLOW_LINKS).use { channel ->
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) {
                check(cancelled)
                if (channel.write(buffer) <= 0) rejected()
            }
            channel.force(true)
        }
        if (!readBytes(pending).contentEquals(bytes)) rejected()
        check(cancelled)
        Files.move(pending,target,ATOMIC_MOVE,REPLACE_EXISTING)
        val observed = readBytes(target)
        if (!observed.contentEquals(bytes)) rejected()
        return decode(observed)
    }

    companion object {
        private val ZERO = UUID(0,0)
        private const val MAGIC = 0x464c5343 // FLSC
        private const val HEADER = 4+1+16+16+8+17+1+4
        private const val ROW = 16+17+1
        private const val HASH = 32
        private const val MAX_BYTES = HEADER+SyncPreview.MAX_ITEMS*ROW+HASH
    }
}
