package com.decopa.filerion.core

/** Observed metadata only; digest verification and explicit consent required to discard. */
data class RecoveryCandidate(val checkpoint: CopyCheckpoint) {
    val bytes: Long get() = requireNotNull(checkpoint.evidence).bytes
}
data class RecoveryInventory(val regularBytes: Long, val regularEntries: Int,
                             val protectedEntries: Int, val candidates: List<RecoveryCandidate>,
                             val externalReviews: List<RecoveryCandidate> = emptyList())
