package com.decopa.filerion.core

import java.util.UUID

/**
 * Candidate contract for the destructive half of a move, AFTER a separately
 * verified new target exists. No production provider is qualified by this
 * class. A trusted adapter must establish exact version conditions, physical
 * separation, durable target retention across the removal effect and a
 * reliable acknowledgement. A metadata timestamp, content hash or a provider
 * capability flag alone is never a version, retention proof or authorization.
 */
internal object ConditionalMove {
    data class ObjectVersion(val scope: DestinationIdentity, val objectId: String,
                             val version: String, val exactName: String,
                             val mime: String, val evidence: StagedCopyEvidence) {
        init {
            require(objectId.isNotBlank() && objectId.length <= 4096 && objectId != scope.folderId &&
                objectId != scope.rootId)
            require(version.isNotBlank() && version.length <= 1024)
            require(DestinationNamePolicy.rejection(exactName) == null && ExportPolicy.validMime(mime))
            require(evidence.bytes <= ExportPolicy.MAX_BYTES)
        }
        fun sameCanonicalObject(other: ObjectVersion): Boolean =
            scope.authority == other.scope.authority && objectId == other.objectId
    }

    /** Exact pair of qualified provider namespaces and semantics revision.
     * Created only by a trusted qualified adapter, never from document flags. */
    data class Contract(val qualificationId: String, val revision: Int,
                        val source: DestinationIdentity, val target: DestinationIdentity) {
        init { require(qualificationId.isNotBlank() && qualificationId.length <= 128 && revision > 0) }
    }

    /** Caller binds a separate explicit source-removal decision to this exact
     * intent. A successful copy, recovered receipt or old approval is not it. */
    data class Intent(val id: UUID, val contract: Contract,
                      val source: ObjectVersion, val target: ObjectVersion) {
        fun structurallyValid(): Boolean =
            source.scope == contract.source && target.scope == contract.target &&
                !source.sameCanonicalObject(target) &&
                source.mime == target.mime && source.evidence == target.evidence
    }

    enum class Separation { DISTINCT, ALIASED, UNKNOWN }
    enum class Retention { DURABLE_AND_PROTECTED, UNKNOWN }
    /** Missing data is not absence. Only an authoritative, exact-object
     * absence observation under current scope may confirm removal. */
    enum class SourcePresence { PRESENT, CONFIRMED_ABSENT, UNKNOWN }
    data class Observation(val source: ObjectVersion?, val target: ObjectVersion?,
                           val sourceRemovalGranted: Boolean, val targetReadGranted: Boolean,
                           val separation: Separation, val retention: Retention,
                           val sourcePresence: SourcePresence) {
        init { require((sourcePresence == SourcePresence.PRESENT) == (source != null)) }
    }

    /** APPLIED acknowledges this exact conditional removal and continued
     * durable target retention, not merely a successful method/HTTP return.
     * NOT_APPLIED is an authoritative refusal with no destructive effect.
     * Everything else, including lost acknowledgement, is UNKNOWN. */
    sealed interface Effect {
        data class Applied(val intent: Intent) : Effect
        data object NotApplied : Effect
        data object Unknown : Effect
    }

    interface Adapter {
        val contract: Contract?
        fun observe(intent: Intent): Observation

        /**
         * Atomic conditional source removal (or a separately proven exclusion
         * and retention protocol). Recheck exact source version, target version
         * and retention, non-aliasing and both current grants at the effect
         * boundary. A path lookup followed by unconditioned unlink is invalid.
         * No fallback, retry, rollback, recreation or target removal.
         */
        fun removeIfExactAndTargetRetained(intent: Intent): Effect
    }

    enum class Phase { INTENT, REMOVAL_PENDING, COMMITTED, NOT_APPLIED, UNRESOLVED }
    data class Record(val intent: Intent, val phase: Phase)
    interface Journal {
        fun read(id: UUID): Record?
        /** Exclusive durable insertion; never replace an existing operation. */
        fun begin(record: Record): Boolean
        /** Durable compare-and-set of the exact prior record; false is refusal. */
        fun transition(expected: Record,next: Record): Boolean
    }
    enum class Result { REFUSED, NOT_APPLIED, COMMITTED, UNRESOLVED, REVIEW_REQUIRED }

    private fun stopped(cancelled: () -> Boolean) =
        cancelled() || Thread.currentThread().isInterrupted

    private fun ready(intent: Intent, observed: Observation): Boolean =
        observed.sourcePresence == SourcePresence.PRESENT &&
            observed.source == intent.source && observed.target == intent.target &&
            observed.sourceRemovalGranted && observed.targetReadGranted &&
            observed.separation == Separation.DISTINCT &&
            observed.retention == Retention.DURABLE_AND_PROTECTED

    /** Candidate orchestrator: durable intent before any effect; no replay
     * even for NOT_APPLIED. A journal implementation is required to supply
     * its real durability and CAS semantics; a host fixture is not that proof. */
    fun execute(approved: Intent, adapter: Adapter, journal: Journal,
                cancelled: () -> Boolean = { false }): Result {
        if (!approved.structurallyValid()) return Result.REFUSED
        val intent = Record(approved,Phase.INTENT)
        val pending = intent.copy(phase=Phase.REMOVAL_PENDING)
        fun finish(phase: Phase,result: Result): Result = try {
            val next = pending.copy(phase=phase)
            if (journal.transition(pending,next) && journal.read(approved.id) == next) result
            else Result.UNRESOLVED
        } catch (_: Exception) { Result.UNRESOLVED }

        // Before journal admission, failure has no effect. A read failure is
        // not an empty journal, and an existing intent is never replayed.
        try {
            if (journal.read(approved.id) != null) return Result.REVIEW_REQUIRED
        } catch (_: Exception) { return Result.REVIEW_REQUIRED }
        try {
            if (adapter.contract != approved.contract || stopped(cancelled) ||
                !ready(approved,adapter.observe(approved)) || stopped(cancelled))
                return Result.REFUSED
        } catch (_: Exception) { return Result.REFUSED }
        try {
            if (!journal.begin(intent)) return Result.REVIEW_REQUIRED
            if (journal.read(approved.id) != intent ||
                !journal.transition(intent,pending) || journal.read(approved.id) != pending)
                return Result.UNRESOLVED
        } catch (_: Exception) { return Result.UNRESOLVED }

        // The pending record is durable before calling the sole effect.
        // An observed mismatch here leaves the source untouched; the adapter
        // MUST also enforce the same conditions atomically at actual removal.
        try {
            if (stopped(cancelled) || adapter.contract != approved.contract ||
                !ready(approved,adapter.observe(approved)) || stopped(cancelled))
                return finish(Phase.NOT_APPLIED,Result.NOT_APPLIED)
        } catch (_: Exception) { return finish(Phase.NOT_APPLIED,Result.NOT_APPLIED) }

        // Recheck the exact pending record after all external observations.
        // A missing or changed journal cannot confer effect authority.
        try {
            if (journal.read(approved.id) != pending) return Result.UNRESOLVED
        } catch (_: Exception) { return Result.UNRESOLVED }
        if (Thread.currentThread().isInterrupted) return finish(Phase.NOT_APPLIED,Result.NOT_APPLIED)
        val effect = try { adapter.removeIfExactAndTargetRetained(approved) }
            catch (_: Exception) { Effect.Unknown }
        if (effect == Effect.NotApplied) return finish(Phase.NOT_APPLIED,Result.NOT_APPLIED)
        if (effect !is Effect.Applied || effect.intent != approved)
            return finish(Phase.UNRESOLVED,Result.UNRESOLVED)

        // A matching acknowledgement is necessary, not sufficient. Retain
        // uncertainty if verification or journal confirmation is unavailable.
        val confirmed = try {
            if (stopped(cancelled) || adapter.contract != approved.contract) false
            else {
                val observed = adapter.observe(approved)
                observed.sourcePresence == SourcePresence.CONFIRMED_ABSENT &&
                    observed.target == approved.target &&
                    observed.targetReadGranted &&
                    observed.retention == Retention.DURABLE_AND_PROTECTED && !stopped(cancelled)
            }
        } catch (_: Exception) { false }
        return if (confirmed) finish(Phase.COMMITTED,Result.COMMITTED)
            else finish(Phase.UNRESOLVED,Result.UNRESOLVED)
    }
}
