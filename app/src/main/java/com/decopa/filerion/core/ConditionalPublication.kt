package com.decopa.filerion.core

import java.util.UUID

/**
 * Candidate native rename / transactional replacement contract.
 * No production provider is qualified. The adapter must enforce all
 * conditions atomically at the effect; observed metadata, a successful
 * descriptor close, or a plain rename/overwrite call is insufficient.
 */
internal object ConditionalPublication {
    enum class Kind { RENAME, REPLACE }
    data class Contract(val id: String,val revision: Int,val kind: Kind,
                        val source: DestinationIdentity,val target: DestinationIdentity) {
        init { require(id.isNotBlank() && id.length <= 128 && revision > 0) }
    }
    data class Intent(val id: UUID,val contract: Contract,
                      val source: ConditionalMove.ObjectVersion,val name: String,
                      val oldTarget: ConditionalMove.ObjectVersion? = null,
                      val recovery: ConditionalMove.ObjectVersion? = null) {
        fun valid(): Boolean {
            if (source.scope != contract.source || DestinationNamePolicy.rejection(name) != null)
                return false
            return when (contract.kind) {
                Kind.RENAME -> contract.source == contract.target &&
                    DestinationNamePolicy.key(source.exactName) != DestinationNamePolicy.key(name) &&
                    oldTarget == null && recovery == null
                Kind.REPLACE -> {
                    val old = oldTarget ?: return false
                    val backup = recovery ?: return false
                    old.scope == contract.target && old.exactName == name &&
                        (source.scope != old.scope ||
                            DestinationNamePolicy.key(source.exactName) != DestinationNamePolicy.key(name)) &&
                        !source.sameCanonicalObject(old) && !backup.sameCanonicalObject(old) &&
                        !backup.sameCanonicalObject(source) && backup.mime == old.mime &&
                        backup.evidence == old.evidence
                }
            }
        }
    }
    enum class Binding { EXACT, ABSENT, UNKNOWN }
    /** ABSENT means authoritative absence at the exact namespace/name,
     * never a failed lookup. Retention includes real physical separation
     * and protection against concurrent modification at the effect. */
    data class Observation(
        val source: ConditionalMove.ObjectVersion?,val target: ConditionalMove.ObjectVersion?,
        val recovery: ConditionalMove.ObjectVersion?,val oldSourceBinding: Binding,
        val targetBinding: Binding,val grantsCurrent: Boolean,
        val protectedInputs: Boolean,val durableResult: Boolean
    )
    sealed interface Effect {
        data class Applied(val intent: Intent,val result: ConditionalMove.ObjectVersion) : Effect
        data object NotApplied : Effect
        data object Unknown : Effect
    }
    interface Adapter {
        val contract: Contract?
        fun observe(intent: Intent): Observation
        /**
         * RENAME: exact source version and exclusive requested name;
         * no unrelated target replacement. REPLACE: exact old target,
         * immutable verified source and durable old-target recovery copy;
         * atomic publication, source and recovery retained. Never implement
         * with delete-then-create, truncation, copy/delete or blind fallback.
         */
        fun publishIfExact(intent: Intent): Effect
    }
    enum class Phase { INTENT, PUBLICATION_PENDING, COMMITTED, NOT_APPLIED, UNRESOLVED }
    data class Record(val intent: Intent,val phase: Phase)
    interface Journal {
        fun read(id: UUID): Record?
        fun begin(record: Record): Boolean
        fun transition(expected: Record,next: Record): Boolean
    }
    enum class Result { REFUSED, REVIEW_REQUIRED, NOT_APPLIED, UNRESOLVED, COMMITTED }

    private fun ready(i: Intent,o: Observation): Boolean =
        o.grantsCurrent && o.protectedInputs && o.source == i.source &&
            o.oldSourceBinding == Binding.EXACT &&
            when (i.contract.kind) {
                Kind.RENAME -> o.targetBinding == Binding.ABSENT && o.target == null && o.recovery == null
                Kind.REPLACE -> o.targetBinding == Binding.EXACT && o.target == i.oldTarget &&
                    o.recovery == i.recovery
            }

    private fun confirmed(i: Intent,result: ConditionalMove.ObjectVersion,o: Observation): Boolean {
        if (result.scope != i.contract.target || result.exactName != i.name ||
            result.mime != i.source.mime || result.evidence != i.source.evidence ||
            o.targetBinding != Binding.EXACT || o.target != result ||
            !o.grantsCurrent || !o.durableResult || !o.protectedInputs) return false
        return when (i.contract.kind) {
            // Conservative native rename: stable canonical ID is required.
            // Providers returning a changed ID need a separate qualified
            // identity continuity contract, not a content-hash guess.
            Kind.RENAME -> result.sameCanonicalObject(i.source) &&
                o.oldSourceBinding == Binding.ABSENT && o.source == null && o.recovery == null
            Kind.REPLACE -> !result.sameCanonicalObject(i.source) &&
                !result.sameCanonicalObject(requireNotNull(i.recovery)) &&
                result != i.oldTarget &&
                (!result.sameCanonicalObject(requireNotNull(i.oldTarget)) ||
                    result.version != i.oldTarget.version) &&
                o.oldSourceBinding == Binding.EXACT &&
                o.source == i.source && o.recovery == i.recovery
        }
    }

    fun execute(i: Intent,adapter: Adapter,journal: Journal,
                cancelled: () -> Boolean = { false }): Result {
        if (!i.valid()) return Result.REFUSED
        fun stopped() = cancelled() || Thread.currentThread().isInterrupted
        val initial = Record(i,Phase.INTENT)
        val pending = initial.copy(phase=Phase.PUBLICATION_PENDING)
        fun finish(phase: Phase,result: Result): Result = try {
            val next = pending.copy(phase=phase)
            if (journal.transition(pending,next) && journal.read(i.id) == next) result
            else Result.UNRESOLVED
        } catch (_: Exception) { Result.UNRESOLVED }
        try {
            if (journal.read(i.id) != null) return Result.REVIEW_REQUIRED
        } catch (_: Exception) { return Result.REVIEW_REQUIRED }
        try {
            if (stopped() || adapter.contract != i.contract ||
                !ready(i,adapter.observe(i)) || stopped()) return Result.REFUSED
        } catch (_: Exception) { return Result.REFUSED }
        try {
            if (!journal.begin(initial)) return Result.REVIEW_REQUIRED
            if (journal.read(i.id) != initial ||
                !journal.transition(initial,pending) || journal.read(i.id) != pending)
                return Result.UNRESOLVED
        } catch (_: Exception) { return Result.UNRESOLVED }
        try {
            if (stopped() || adapter.contract != i.contract ||
                !ready(i,adapter.observe(i)) || stopped())
                return finish(Phase.NOT_APPLIED,Result.NOT_APPLIED)
        } catch (_: Exception) { return finish(Phase.NOT_APPLIED,Result.NOT_APPLIED) }
        try {
            if (journal.read(i.id) != pending) return Result.UNRESOLVED
        } catch (_: Exception) { return Result.UNRESOLVED }
        if (Thread.currentThread().isInterrupted) return finish(Phase.NOT_APPLIED,Result.NOT_APPLIED)
        val effect = try { adapter.publishIfExact(i) } catch (_: Exception) { Effect.Unknown }
        if (effect == Effect.NotApplied) return finish(Phase.NOT_APPLIED,Result.NOT_APPLIED)
        if (effect !is Effect.Applied || effect.intent != i)
            return finish(Phase.UNRESOLVED,Result.UNRESOLVED)
        val verified = try {
            !stopped() && adapter.contract == i.contract &&
                confirmed(i,effect.result,adapter.observe(i)) && !stopped()
        } catch (_: Exception) { false }
        return if (verified) finish(Phase.COMMITTED,Result.COMMITTED)
            else finish(Phase.UNRESOLVED,Result.UNRESOLVED)
    }
}
