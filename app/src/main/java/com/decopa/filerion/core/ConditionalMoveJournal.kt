package com.decopa.filerion.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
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
            val observed = ConditionalIntentSlots.inspect(directory,"move",ConditionalMove.Phase.entries,
                ConditionalMove.Phase.INTENT,ConditionalMove.Phase.REMOVAL_PENDING,TERMINAL,cancelled)
            return Review(java.util.Collections.unmodifiableList(observed.rows.map {
                ReviewRow(it.id,it.phase)
            }),observed.complete)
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
