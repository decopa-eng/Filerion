package com.decopa.filerion.core

/** Model only: no file operations or persistence. An unresolved publish must be reconciled, never blindly retried. */
enum class CopyPhase { PLANNED, STAGING, VERIFIED, PUBLISHING, COMMITTED, CANCELLED, FAILED, UNRESOLVED }
enum class CopyEvent { START, VERIFY, BEGIN_PUBLISH, CONFIRM, CANCEL, FAIL, INTERRUPTED }

data class CopyProgress(val phase: CopyPhase = CopyPhase.PLANNED) {
    fun advance(event: CopyEvent): CopyProgress? {
        val next = when (phase) {
            CopyPhase.PLANNED -> when (event) {
                CopyEvent.START -> CopyPhase.STAGING
                CopyEvent.CANCEL -> CopyPhase.CANCELLED
                CopyEvent.FAIL, CopyEvent.INTERRUPTED -> CopyPhase.FAILED
                else -> null
            }
            CopyPhase.STAGING -> when (event) {
                CopyEvent.VERIFY -> CopyPhase.VERIFIED
                CopyEvent.CANCEL -> CopyPhase.CANCELLED
                CopyEvent.FAIL, CopyEvent.INTERRUPTED -> CopyPhase.FAILED
                else -> null
            }
            CopyPhase.VERIFIED -> when (event) {
                CopyEvent.BEGIN_PUBLISH -> CopyPhase.PUBLISHING
                CopyEvent.CANCEL -> CopyPhase.CANCELLED
                CopyEvent.FAIL, CopyEvent.INTERRUPTED -> CopyPhase.FAILED
                else -> null
            }
            CopyPhase.PUBLISHING -> when (event) {
                CopyEvent.CONFIRM -> CopyPhase.COMMITTED
                CopyEvent.CANCEL, CopyEvent.FAIL, CopyEvent.INTERRUPTED -> CopyPhase.UNRESOLVED
                else -> null
            }
            else -> null
        }
        return next?.let(::CopyProgress)
    }
}
