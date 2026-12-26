package com.decopa.filerion.core

/** Immutable accounting: callers must serialize reservation updates. No IO or allocation is performed. */
data class ByteBudget(val limit: Long, val reserved: Long = 0) {
    init { require(limit >= 0 && reserved in 0..limit) }

    fun reserve(bytes: Long): ByteBudget? {
        require(bytes >= 0)
        if (bytes > limit - reserved) return null
        return copy(reserved = reserved + bytes)
    }

    fun release(bytes: Long): ByteBudget? {
        require(bytes >= 0)
        if (bytes > reserved) return null
        return copy(reserved = reserved - bytes)
    }
}
