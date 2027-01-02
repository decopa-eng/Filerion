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
        if (!Files.isRegularFile(file,NOFOLLOW_LINKS)) reject()
        val buffer = ByteBuffer.allocate(MAX_RECORD_BYTES+1)
        FileChannel.open(file,READ,NOFOLLOW_LINKS).use { channel ->
            while (buffer.hasRemaining()) {
                val n = channel.read(buffer)
                if (n < 0) break
                if (n == 0) reject()
            }
        }
        if (buffer.position() > MAX_RECORD_BYTES) reject()
        val bytes = buffer.array().copyOf(buffer.position())
        val phase = ConditionalMove.Phase.entries.firstOrNull { encoded(it).contentEquals(bytes) }
            ?: reject()
        return phase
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
