package com.decopa.filerion.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.file.Path
import java.security.MessageDigest
import java.util.UUID

/** Candidate durable publication intent journal; separate private namespace.
 * No raw names or provider metadata stored, no reconstruction of approval.
 * Only a qualified production adapter may ever use this to perform effects. */
internal class ConditionalPublicationJournal(directory: Path,
    private val approved: ConditionalPublication.Intent) : ConditionalPublication.Journal {
    init { require(approved.valid()) }
    private val slots = ConditionalIntentSlots(directory,approved.id,commitment(approved),"publish",
        ConditionalPublication.Phase.entries,ConditionalPublication.Phase.INTENT,
        ConditionalPublication.Phase.PUBLICATION_PENDING,
        TERMINAL)

    override fun read(id: UUID): ConditionalPublication.Record? {
        if (id != approved.id) throw IOException("Conditional publication journal unavailable")
        return slots.read()?.let { ConditionalPublication.Record(approved,it) }
    }

    override fun begin(record: ConditionalPublication.Record): Boolean =
        record == ConditionalPublication.Record(approved,ConditionalPublication.Phase.INTENT) && slots.begin()

    override fun transition(expected: ConditionalPublication.Record,next: ConditionalPublication.Record): Boolean =
        expected.intent == approved && next.intent == approved &&
            slots.transition(expected.phase,next.phase)

    companion object {
        private val TERMINAL = setOf(ConditionalPublication.Phase.COMMITTED,
            ConditionalPublication.Phase.NOT_APPLIED,ConditionalPublication.Phase.UNRESOLVED)

        fun inspect(directory: Path,cancelled: () -> Boolean = { false }) =
            ConditionalIntentSlots.inspect(directory,"publish",ConditionalPublication.Phase.entries,
                ConditionalPublication.Phase.INTENT,ConditionalPublication.Phase.PUBLICATION_PENDING,
                TERMINAL,cancelled)

        private fun commitment(intent: ConditionalPublication.Intent): String {
            val bytes = ByteArrayOutputStream()
            DataOutputStream(bytes).use { out ->
                out.writeUTF("FILERION-CONDITIONAL-PUBLICATION-1")
                out.writeLong(intent.id.mostSignificantBits)
                out.writeLong(intent.id.leastSignificantBits)
                fun scope(value: DestinationIdentity) {
                    out.writeUTF(value.authority)
                    out.writeUTF(value.rootId)
                    out.writeUTF(value.folderId)
                }
                fun obj(value: ConditionalMove.ObjectVersion?) {
                    out.writeBoolean(value != null)
                    if (value == null) return
                    scope(value.scope)
                    out.writeUTF(value.objectId)
                    out.writeUTF(value.version)
                    out.writeUTF(value.exactName)
                    out.writeUTF(value.mime)
                    out.writeLong(value.evidence.bytes)
                    out.writeUTF(value.evidence.sha256)
                }
                out.writeUTF(intent.contract.id)
                out.writeInt(intent.contract.revision)
                out.writeUTF(intent.contract.kind.name)
                scope(intent.contract.source)
                scope(intent.contract.target)
                out.writeUTF(intent.name)
                obj(intent.source)
                obj(intent.oldTarget)
                obj(intent.recovery)
            }
            return MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray())
                .joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') }
        }
    }
}
