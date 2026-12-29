package com.decopa.filerion.core

import java.io.InputStream

/** Two explicitly selected streams, observed sequentially. Equality means
 * the observed lengths and SHA-256 digests matched, not stable file identity,
 * a common version, provider authorization, or a sync mutation decision. */
internal object DocumentComparison {
    const val MAX_BYTES = ExportPolicy.MAX_BYTES
    data class Result(val firstBytes: Long, val secondBytes: Long, val matched: Boolean)

    fun compare(first: () -> InputStream, second: () -> InputStream,
                cancelled: () -> Boolean = { false }): Result =
        compareScoped(first,second,cancelled) {}

    /** Caller supplies the current authorization check for both selected
     * documents. Check before either read and again after both stream closes.
     * A point-in-time check is not an atomic provider version or grant lease. */
    fun compareScoped(first: () -> InputStream, second: () -> InputStream,
                      cancelled: () -> Boolean, checkAccess: () -> Unit): Result {
        val buffer = ByteArray(64 * 1024)
        try {
            checkAccess()
            val a = StagedCopy.hashBounded(first,MAX_BYTES,buffer,cancelled)
            buffer.fill(0)
            checkAccess()
            val b = StagedCopy.hashBounded(second,MAX_BYTES,buffer,cancelled)
            checkAccess()
            return Result(a.bytes,b.bytes,a == b)
        } finally { buffer.fill(0) }
    }
}
