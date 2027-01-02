package com.decopa.filerion.core

/** Monotonic observation of target access during a single publication.
 * The caller must still enforce the target identity, empty-target and
 * journal contracts. Never treat a restored grant as continuing authority. */
internal class PublicationAccess(private val permitted: () -> Boolean) {
    private var denied = false

    fun requireCurrent() {
        if (denied) throw SecurityException("Publication grant previously denied")
        val allowed = try { permitted() } catch (failure: RuntimeException) {
            denied = true
            throw failure
        }
        if (!allowed) {
            denied = true
            throw SecurityException("Publication grant revoked")
        }
    }
}
