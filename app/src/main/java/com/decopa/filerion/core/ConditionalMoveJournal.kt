package com.decopa.filerion.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest
import java.util.UUID

/**
 * Candidate append-only journal in a dedicated, existing app-private directory.
 * A store is bound to one separately approved intent. Persist only a canonical
 * commitment, never raw provider identities, names or version strings.
 * Unknown/corrupt/partial records block replay. No deletion or repair here.
 * File and directory force must succeed; this does not certify device
 * power-loss durability, malicious modification or rollback resistance.
 * Dedicated single-owner workspace required; no production caller yet.
 */
internal class ConditionalMoveJournal(private val directory: Path,
                                      private val approved: ConditionalMove.Intent) : ConditionalMove.Journal {
    private val commitment = commitment(approved)
    init { require(approved.structurallyValid()) }

    private fun reject(): Nothing = throw IOException("Conditional move journal unavailable")
    private fun requireDirectory() {
        if (!Files.isDirectory(directory,NOFOLLOW_LINKS)) reject()
    }
    private fun path(slot: Int) = directory.resolve("${approved.id}.move.$slot")

    private fun encoded(phase: ConditionalMove.Phase): ByteArray {
        val body = "1|${approved.id}|$commitment|${phase.name}"
        return (body+"|"+MergeSourceExclusion.fingerprint(body)).toByteArray(Charsets.UTF_8)
    }

    private fun readSlot(slot: Int): ConditionalMove.Phase? {
        val file = path(slot)
        if (Files.notExists(file,NOFOLLOW_LINKS)) return null
        val slotRecord = decodeSlot(file,approved.id)
        if (slotRecord.commitment != commitment) reject()
        return slotRecord.phase
    }

    @Synchronized
    override fun read(id: UUID): ConditionalMove.Record? {
        if (id != approved.id) reject()
        requireDirectory()
        val first = readSlot(0)
        val pending = readSlot(1)
        val final = readSlot(2)
        if (first == null) {
            if (pending != null || final != null) reject()
            return null
        }
        if (first != ConditionalMove.Phase.INTENT) reject()
        if (pending == null) {
            if (final != null) reject()
            return ConditionalMove.Record(approved,first)
        }
        if (pending != ConditionalMove.Phase.REMOVAL_PENDING ||
            (final != null && final !in TERMINAL)) reject()
        return ConditionalMove.Record(approved,final ?: pending)
    }

    @Synchronized
    override fun begin(record: ConditionalMove.Record): Boolean {
        if (record != ConditionalMove.Record(approved,ConditionalMove.Phase.INTENT)) return false
        if (read(approved.id) != null) return false
        // Reserve capacity for all three records; never evict old evidence.
        // Single-owner directory: the count is a logical bound, not a
        // filesystem reservation or a cross-process allocation protocol.
        var count = 0
        val operations = HashSet<UUID>()
        Files.newDirectoryStream(directory).use { entries ->
            for (entry in entries) {
                if (++count > MAX_ENTRIES || !Files.isRegularFile(entry,NOFOLLOW_LINKS) ||
                    Files.size(entry) > MAX_RECORD_BYTES) reject()
                val name = entry.fileName.toString()
                val id = try { UUID.fromString(name.substringBefore(".move.")) }
                    catch (_: IllegalArgumentException) { reject() }
                if ((0..2).none { name == "$id.move.$it" }) reject()
                operations.add(id)
                // Reserve the full three-slot budget for each admitted or
                // interrupted operation, not only its currently written files.
                if (operations.size >= MAX_ENTRIES/3) reject()
            }
        }
        return append(0,record)
    }

    @Synchronized
    override fun transition(expected: ConditionalMove.Record,next: ConditionalMove.Record): Boolean {
        if (expected.intent != approved || next.intent != approved ||
            read(approved.id) != expected) return false
        val slot = when {
            expected.phase == ConditionalMove.Phase.INTENT &&
                next.phase == ConditionalMove.Phase.REMOVAL_PENDING -> 1
            expected.phase == ConditionalMove.Phase.REMOVAL_PENDING && next.phase in TERMINAL -> 2
            else -> return false
        }
        return append(slot,next)
    }

    private fun append(slot: Int,record: ConditionalMove.Record): Boolean {
        requireDirectory()
        val bytes = encoded(record.phase)
        if (bytes.size > MAX_RECORD_BYTES || Thread.currentThread().isInterrupted) reject()
        // Exclusive append of a new slot. Even a partial write remains as
        // protected evidence and prevents another attempt with this ID.
        FileChannel.open(path(slot),CREATE_NEW,WRITE,NOFOLLOW_LINKS).use { channel ->
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) {
                if (channel.write(buffer) <= 0) reject()
            }
            channel.force(true)
        }
        FileChannel.open(directory,READ,NOFOLLOW_LINKS).use { it.force(true) }
        if (read(approved.id) != record) reject()
        return true
    }

    companion object {
        internal const val MAX_RECORD_BYTES = 256
        internal const val MAX_ENTRIES = 768
        private val TERMINAL = setOf(ConditionalMove.Phase.COMMITTED,
            ConditionalMove.Phase.NOT_APPLIED,ConditionalMove.Phase.UNRESOLVED)

        private data class Slot(val commitment: String,val phase: ConditionalMove.Phase)

        private fun decodeSlot(file: Path,id: UUID): Slot {
            fun invalid(): Nothing = throw IOException("Invalid move journal slot")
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
            val phase = ConditionalMove.Phase.entries.firstOrNull { it.name == fields[3] } ?: invalid()
            val body = "1|$id|${fields[2]}|${phase.name}"
            if (!(body+"|"+MergeSourceExclusion.fingerprint(body)).toByteArray(Charsets.UTF_8)
                    .contentEquals(bytes)) invalid()
            return Slot(fields[2],phase)
        }

        /** Historical record observations only. Not an approved Intent,
         * effect receipt or current provider observation. No commitments,
         * names, paths or provider IDs escape this inspection. */
        data class ReviewRow(val id: UUID,val phase: ConditionalMove.Phase?)
        data class Review(val rows: List<ReviewRow>,val complete: Boolean)

        fun inspect(directory: Path,cancelled: () -> Boolean = { false }): Review {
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
                    val id = try { UUID.fromString(name.substringBefore(".move.")) }
                        catch (_: IllegalArgumentException) { null }
                    if (id == null || (0..2).none { name == "$id.move.$it" }) {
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
                        val path = directory.resolve("$id.move.$slot")
                        if (Files.notExists(path,NOFOLLOW_LINKS)) null else decodeSlot(path,id)
                    }
                    val first = slots[0]
                    val pending = slots[1]
                    val final = slots[2]
                    if (first?.phase != ConditionalMove.Phase.INTENT ||
                        (pending != null && pending.phase != ConditionalMove.Phase.REMOVAL_PENDING) ||
                        (final != null && (pending == null || final.phase !in TERMINAL)) ||
                        slots.filterNotNull().map { it.commitment }.toSet().size != 1) null
                    else final?.phase ?: pending?.phase ?: first.phase
                } catch (_: IOException) { null }
                ReviewRow(id,phase)
            }
            check()
            return Review(java.util.Collections.unmodifiableList(rows),complete)
        }

        private fun commitment(intent: ConditionalMove.Intent): String {
            val bytes = ByteArrayOutputStream()
            DataOutputStream(bytes).use { out ->
                // Length-delimited UTF-16 code-unit preserving modified UTF-8
                // prevents ambiguous concatenation of opaque identity fields.
                out.writeUTF("FILERION-CONDITIONAL-MOVE-1")
                out.writeLong(intent.id.mostSignificantBits)
                out.writeLong(intent.id.leastSignificantBits)
                fun scope(value: DestinationIdentity) {
                    out.writeUTF(value.authority)
                    out.writeUTF(value.rootId)
                    out.writeUTF(value.folderId)
                }
                fun obj(value: ConditionalMove.ObjectVersion) {
                    scope(value.scope)
                    out.writeUTF(value.objectId)
                    out.writeUTF(value.version)
                    out.writeUTF(value.exactName)
                    out.writeUTF(value.mime)
                    out.writeLong(value.evidence.bytes)
                    out.writeUTF(value.evidence.sha256)
                }
                out.writeUTF(intent.contract.qualificationId)
                out.writeInt(intent.contract.revision)
                scope(intent.contract.source)
                scope(intent.contract.target)
                obj(intent.source)
                obj(intent.target)
            }
            return MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray())
                .joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') }
        }
    }
}
