package com.decopa.filerion.core

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.util.UUID

/** Shared three-slot append-only storage; one dedicated single-owner private
 * namespace per operation family. Never creates directories or erases evidence.
 * Force/readback is required but is not device power-loss qualification. */
internal class ConditionalIntentSlots<P : Enum<P>>(
    private val directory: Path, private val id: UUID, private val commitment: String,
    private val suffix: String, private val phases: List<P>, private val initial: P,
    private val pending: P, private val terminal: Set<P>
) {
    init {
        require(suffix == "move" || suffix == "publish")
        require(MergeSourceExclusion.validFingerprint(commitment))
    }
    private fun reject(): Nothing = throw IOException("Conditional intent journal unavailable")
    private fun requireDirectory() {
        if (!Files.isDirectory(directory,NOFOLLOW_LINKS)) reject()
    }
    private fun path(slot: Int) = directory.resolve("$id.$suffix.$slot")
    private fun readSlot(slot: Int): P? {
        val path = path(slot)
        if (Files.notExists(path,NOFOLLOW_LINKS)) return null
        val record = decodeSlot(path,id,phases)
        if (record.commitment != commitment) reject()
        return record.phase
    }

    @Synchronized fun read(): P? {
        requireDirectory()
        val first = readSlot(0)
        val second = readSlot(1)
        val final = readSlot(2)
        if (first == null) {
            if (second != null || final != null) reject()
            return null
        }
        if (first != initial) reject()
        if (second == null) {
            if (final != null) reject()
            return first
        }
        if (second != pending || (final != null && final !in terminal)) reject()
        return final ?: second
    }

    @Synchronized fun begin(): Boolean {
        if (read() != null) return false
        var count = 0
        val operations = HashSet<UUID>()
        Files.newDirectoryStream(directory).use { entries ->
            for (entry in entries) {
                if (++count > MAX_ENTRIES || !Files.isRegularFile(entry,NOFOLLOW_LINKS) ||
                    Files.size(entry) > MAX_RECORD_BYTES) reject()
                val name = entry.fileName.toString()
                val existing = try { UUID.fromString(name.substringBefore(".$suffix.")) }
                    catch (_: IllegalArgumentException) { reject() }
                if ((0..2).none { name == "$existing.$suffix.$it" }) reject()
                operations.add(existing)
                if (operations.size >= MAX_ENTRIES/3) reject()
            }
        }
        return append(0,initial)
    }

    @Synchronized fun transition(expected: P,next: P): Boolean {
        if (read() != expected) return false
        val slot = when {
            expected == initial && next == pending -> 1
            expected == pending && next in terminal -> 2
            else -> return false
        }
        return append(slot,next)
    }

    private fun append(slot: Int,phase: P): Boolean {
        requireDirectory()
        val bytes = encode(id,commitment,phase)
        if (bytes.size > MAX_RECORD_BYTES || Thread.currentThread().isInterrupted) reject()
        FileChannel.open(path(slot),CREATE_NEW,WRITE,NOFOLLOW_LINKS).use { channel ->
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) if (channel.write(buffer) <= 0) reject()
            channel.force(true)
        }
        FileChannel.open(directory,READ,NOFOLLOW_LINKS).use { it.force(true) }
        if (read() != phase) reject()
        return true
    }

    companion object {
        const val MAX_RECORD_BYTES = 256
        const val MAX_ENTRIES = 768
        data class Slot<P>(val commitment: String,val phase: P)

        /** Bounded historical observations, not effect authority or current provider status. */
        data class ReviewRow<P>(val id: UUID,val phase: P?)
        data class Review<P>(val rows: List<ReviewRow<P>>,val complete: Boolean)

        fun <P : Enum<P>> inspect(directory: Path,suffix: String,phases: List<P>,
                                  initial: P,pendingPhase: P,terminal: Set<P>,
                                  cancelled: () -> Boolean = { false }): Review<P> {
            require(suffix == "move" || suffix == "publish")
            fun check() {
                if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            }
            check()
            // Never create a workspace during inspection.
            if (Files.notExists(directory,NOFOLLOW_LINKS)) return Review(emptyList(),true)
            if (!Files.isDirectory(directory,NOFOLLOW_LINKS)) return Review(emptyList(),false)
            val ids = HashSet<UUID>()
            var complete = true
            var count = 0
            Files.newDirectoryStream(directory).use { entries ->
                for (entry in entries) {
                    check()
                    if (++count > MAX_ENTRIES) { complete = false; break }
                    val name = entry.fileName.toString()
                    val id = try { UUID.fromString(name.substringBefore(".$suffix.")) }
                        catch (_: IllegalArgumentException) { null }
                    if (id == null || (0..2).none { name == "$id.$suffix.$it" }) {
                        complete = false
                        continue
                    }
                    ids.add(id)
                    if (ids.size > MAX_ENTRIES/3) { complete = false; break }
                }
            }
            val rows = ids.sortedBy { it.toString() }.take(MAX_ENTRIES/3).map { id ->
                check()
                val phase = try {
                    val slots = (0..2).map { slot ->
                        val path = directory.resolve("$id.$suffix.$slot")
                        if (Files.notExists(path,NOFOLLOW_LINKS)) null else decodeSlot(path,id,phases)
                    }
                    val first = slots[0]
                    val pending = slots[1]
                    val final = slots[2]
                    if (first == null || first.phase != initial ||
                        (pending != null && pending.phase != pendingPhase) ||
                        (final != null && (pending == null || final.phase !in terminal)) ||
                        slots.filterNotNull().map { it.commitment }.toSet().size != 1) null
                    else final?.phase ?: pending?.phase ?: first.phase
                } catch (_: IOException) { null }
                ReviewRow(id,phase)
            }
            check()
            return Review(java.util.Collections.unmodifiableList(rows),complete)
        }

        private fun <P : Enum<P>> encode(id: UUID,commitment: String,phase: P): ByteArray {
            val body = "1|$id|$commitment|${phase.name}"
            return (body+"|"+MergeSourceExclusion.fingerprint(body)).toByteArray(Charsets.UTF_8)
        }

        fun <P : Enum<P>> decodeSlot(file: Path,id: UUID,phases: List<P>): Slot<P> {
            fun invalid(): Nothing = throw IOException("Invalid conditional intent slot")
            if (!Files.isRegularFile(file,NOFOLLOW_LINKS)) invalid()
            val buffer = ByteBuffer.allocate(MAX_RECORD_BYTES+1)
            FileChannel.open(file,READ,NOFOLLOW_LINKS).use { channel ->
                while (buffer.hasRemaining()) {
                    val n = channel.read(buffer)
                    if (n < 0) break
                    if (n == 0) invalid()
                }
            }
            if (buffer.position() > MAX_RECORD_BYTES) invalid()
            val bytes = buffer.array().copyOf(buffer.position())
            val fields = bytes.toString(Charsets.UTF_8).split('|')
            if (fields.size != 5 || fields[0] != "1" || fields[1] != id.toString() ||
                !MergeSourceExclusion.validFingerprint(fields[2])) invalid()
            val phase = phases.firstOrNull { it.name == fields[3] } ?: invalid()
            if (!encode(id,fields[2],phase).contentEquals(bytes)) invalid()
            return Slot(fields[2],phase)
        }
    }
}
