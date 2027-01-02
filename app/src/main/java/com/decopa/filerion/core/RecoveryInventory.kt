package com.decopa.filerion.core

/** Observed metadata only; digest verification and explicit consent required to discard. */
data class RecoveryCandidate(val checkpoint: CopyCheckpoint) {
    val bytes: Long get() = requireNotNull(checkpoint.evidence).bytes
}
data class RecoveryInventory(val regularBytes: Long, val regularEntries: Int,
                             val protectedEntries: Int, val candidates: List<RecoveryCandidate>,
                             val externalReviews: List<RecoveryCandidate> = emptyList(),
                             val protectedJournals: List<ProtectedRecoveryJournal> = emptyList(),
                             val protectedJournalCount: Int = 0,
                             internal val protectedJournalIds: List<java.util.UUID> = emptyList())

internal const val PROTECTED_JOURNAL_PAGE_SIZE = 64

/** Read-only observation, never a recovery candidate or an effect receipt.
 * No path, provider ID, fingerprint or content digest is exposed. */
data class ProtectedRecoveryJournal(val operationId: java.util.UUID, val phase: CopyPhase?,
                                    val payload: RecoveryPayloadObservation)
enum class RecoveryPayloadObservation { ABSENT, PRESENT_UNVERIFIED, UNKNOWN_OR_INCONSISTENT }
