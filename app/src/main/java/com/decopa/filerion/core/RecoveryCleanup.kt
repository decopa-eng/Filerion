package com.decopa.filerion.core

/** One explicit selection of private recovery copies, never provider trash.
 * Only historical committed/cancelled copies are offered in bulk; even these
 * may be the last available bytes. No inference of current external retention. */
internal class RecoveryCleanup private constructor(
    private val selected: List<RecoveryCandidate>
) {
    enum class State { REMOVED, ALREADY_ABSENT, UNCONFIRMED, CANCELLED, NOT_ATTEMPTED }
    data class Outcome(val candidate: RecoveryCandidate,val state: State)
    private val consumed = java.util.concurrent.atomic.AtomicBoolean(false)

    fun execute(stager: PrivateCopyStager,cancelled: () -> Boolean): List<Outcome> {
        if (!consumed.compareAndSet(false,true)) throw java.io.IOException("Cleanup consent consumed")
        var stopped = false
        val rows = selected.map { candidate ->
            val state = when {
                stopped -> State.NOT_ATTEMPTED
                cancelled() || Thread.currentThread().isInterrupted -> {
                    stopped = true
                    State.CANCELLED
                }
                else -> try {
                    when (stager.discardRecovery(candidate,cancelled)) {
                        StageDiscardResult.REMOVED -> State.REMOVED
                        StageDiscardResult.ALREADY_ABSENT -> State.ALREADY_ABSENT
                    }
                } catch (failure: Exception) {
                    stopped = true
                    if (failure is InterruptedException) Thread.currentThread().interrupt()
                    // An exception may occur after an effect. Do not assert
                    // cancellation preserved the bytes or that removal failed.
                    State.UNCONFIRMED
                }
            }
            Outcome(candidate,state)
        }
        return java.util.Collections.unmodifiableList(rows)
    }

    companion object {
        const val MAX_ITEMS = 32
        fun offered(inventory: RecoveryInventory): List<RecoveryCandidate> =
            inventory.candidates.filter { candidate ->
                val c = candidate.checkpoint
                c.evidence != null && when (c.progress.phase) {
                    CopyPhase.COMMITTED -> c.revision == 4L && c.externalTargetSha256 != null
                    CopyPhase.CANCELLED -> c.revision == 3L && c.externalTargetSha256 == null
                    else -> false
                }
            }.take(MAX_ITEMS)

        fun create(inventory: RecoveryInventory,selected: List<RecoveryCandidate>): RecoveryCleanup? {
            val offered = offered(inventory)
            if (selected.size !in 1..MAX_ITEMS ||
                selected.map { it.checkpoint.id }.toSet().size != selected.size ||
                selected.any { chosen -> offered.none { it === chosen } }) return null
            return RecoveryCleanup(java.util.Collections.unmodifiableList(ArrayList(selected)))
        }
    }
}
