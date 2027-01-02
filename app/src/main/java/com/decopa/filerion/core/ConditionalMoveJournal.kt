package com.decopa.filerion.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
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
    init { require(approved.structurallyValid()) }
    private val slots = ConditionalIntentSlots(directory,approved.id,commitment(approved),"move",
        ConditionalMove.Phase.entries,ConditionalMove.Phase.INTENT,
        ConditionalMove.Phase.REMOVAL_PENDING,TERMINAL)

    override fun read(id: UUID): ConditionalMove.Record? {
        if (id != approved.id) throw IOException("Conditional move journal unavailable")
        return slots.read()?.let { ConditionalMove.Record(approved,it) }
    }

    override fun begin(record: ConditionalMove.Record): Boolean =
        record == ConditionalMove.Record(approved,ConditionalMove.Phase.INTENT) && slots.begin()

    override fun transition(expected: ConditionalMove.Record,next: ConditionalMove.Record): Boolean =
        expected.intent == approved && next.intent == approved &&
            slots.transition(expected.phase,next.phase)

    companion object {
        internal const val MAX_RECORD_BYTES = ConditionalIntentSlots.MAX_RECORD_BYTES
        internal const val MAX_ENTRIES = ConditionalIntentSlots.MAX_ENTRIES
        private val TERMINAL = setOf(ConditionalMove.Phase.COMMITTED,
            ConditionalMove.Phase.NOT_APPLIED,ConditionalMove.Phase.UNRESOLVED)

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
                        if (Files.notExists(path,NOFOLLOW_LINKS)) null else ConditionalIntentSlots.decodeSlot(path,id,ConditionalMove.Phase.entries)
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
