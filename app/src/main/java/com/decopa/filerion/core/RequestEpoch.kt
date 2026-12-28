package com.decopa.filerion.core

/** Main-thread-confined identity token; invalidated queries cannot publish stale results. */
class RequestEpoch {
    private var current: Any? = null
    fun begin(): Any = Any().also { current = it }
    fun invalidate() { current = null }
    fun isCurrent(token: Any): Boolean = current === token
}

/** Display-only sanitization; the original provider identity/name is never rewritten. */
object DisplayLabel {
    internal fun safeChar(ch: Char): Char =
        if (ch.isISOControl() || ch in '\u202a'..'\u202e' ||
            ch in '\u2066'..'\u2069' || ch == '\u200e' || ch == '\u200f' ||
            ch == '\u061c' || ch == '\u2028' || ch == '\u2029') '\ufffd' else ch

    fun safe(name: String): String = buildString(name.length) {
        for (ch in name) append(safeChar(ch))
    }
}
