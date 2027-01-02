package com.decopa.filerion.core

/** Nonblocking process-local revocation and closed admission.
 * No persisted unlock or hardware claim. */
internal class SensitiveSessionEpoch {
    class Token internal constructor()
    private val epoch = java.util.concurrent.atomic.AtomicReference<Token?>(Token())
    fun capture(): Token? = epoch.get()
    fun current(token: Token): Boolean = epoch.get() === token
    fun blocked(): Boolean = epoch.get() == null
    fun revoke() { epoch.updateAndGet { if (it == null) null else Token() } }
    fun block() { epoch.set(null) }
    fun unblock() { epoch.compareAndSet(null,Token()) }
}

/** Sticky live authority for an individual remote candidate session. The
 * supplied observation must be fast, thread-safe and tied to the exact
 * approved account/profile, endpoint and permission generation. No network
 * call is made here. Once denied, only a newly authorized session can proceed.
 * Cooperative checks do not retract an already completed remote read. */
internal class RemoteSessionAdmission(private val live: () -> Boolean) {
    private var retired = false
    @Synchronized fun permitted(): Boolean {
        if (retired) return false
        if (!try { live() } catch (_: Exception) { false }) retired = true
        return !retired
    }
    @Synchronized fun retire() { retired = true }
}
