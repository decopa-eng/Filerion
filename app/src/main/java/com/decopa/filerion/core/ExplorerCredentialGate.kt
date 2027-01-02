package com.decopa.filerion.core

/**
 * Explicit, persistent Explorer UI lock. Trusted Android credential result
 * only; never persist challenges or successful authentication tokens.
 * Not encryption, an OS user boundary, a provider grant or an app-wide lock.
 * Main-thread confined.
 */
internal class ExplorerCredentialGate(initiallyLocked: Boolean,private val clock: () -> Long) {
    var locked = initiallyLocked
        private set
    private data class Pending(val request: Int,val started: Long)
    private var pending: Pending? = null
    val awaiting: Boolean get() = pending != null

    /** Return whether persistence was confirmed. Even failed persistence
     * keeps the live instance locked; caller must disclose the failure. */
    fun lock(persist: (Boolean) -> Boolean): Boolean {
        pending = null
        locked = true
        return try { persist(true) } catch (_: Exception) { false }
    }

    fun begin(request: Int): Boolean {
        if (!locked || pending != null || request < 0) return false
        val now = clock()
        if (now < 0) return false
        pending = Pending(request,now)
        return true
    }

    fun owns(request: Int): Boolean = pending?.request == request

    fun abandon() { pending = null }

    /** The caller must also validate the live platform request code and
     * current secure device state. Failed persistence never unlocks the UI. */
    fun complete(request: Int,authenticated: Boolean,persist: (Boolean) -> Boolean): Boolean {
        val expected = pending ?: return false
        if (expected.request != request) return false
        pending = null
        val now = clock()
        if (!locked || !authenticated || now < expected.started ||
            now-expected.started >= REQUEST_MS) return false
        if (!try { persist(false) } catch (_: Exception) { false }) return false
        locked = false
        return true
    }

    companion object { const val REQUEST_MS = 60_000L }
}
