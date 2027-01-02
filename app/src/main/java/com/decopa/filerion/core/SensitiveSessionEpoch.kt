package com.decopa.filerion.core

/** Nonblocking process-local revocation. No persisted unlock or hardware claim. */
internal class SensitiveSessionEpoch {
    class Token internal constructor()
    private val epoch = java.util.concurrent.atomic.AtomicReference(Token())
    fun capture(): Token = epoch.get()
    fun current(token: Token): Boolean = epoch.get() === token
    fun revoke() { epoch.set(Token()) }
}
