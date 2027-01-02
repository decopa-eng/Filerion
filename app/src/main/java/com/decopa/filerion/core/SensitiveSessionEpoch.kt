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
