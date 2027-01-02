package com.decopa.filerion.core

/** Main-thread-confined, short-lived permission to display one verified
 * observation. Not a key lease, authentication factor or storage grant.
 * No wall-clock time, serialization, extension or restoration. */
internal class ForegroundDisclosure(private val clock: () -> Long) {
    class Token internal constructor()
    private var current: Token? = null
    private var issued = 0L

    fun issue(): Token {
        issued = clock()
        require(issued >= 0)
        return Token().also { current = it }
    }

    fun permits(token: Token?): Boolean {
        if (token == null || current !== token) return false
        val now = clock()
        if (now < issued || now-issued >= WINDOW_MS) {
            current = null
            return false
        }
        return true
    }

    fun revoke() { current = null }

    companion object { const val WINDOW_MS = 60_000L }
}
