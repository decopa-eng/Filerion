package com.decopa.filerion.core

import java.io.InputStream

/** Two explicitly selected streams, observed sequentially. Equality means
 * the observed lengths and SHA-256 digests matched, not stable file identity,
 * a common version, provider authorization, or a sync mutation decision. */
internal object DocumentComparison {
    const val MAX_BYTES = ExportPolicy.MAX_BYTES
    data class Result(val firstBytes: Long, val secondBytes: Long, val matched: Boolean)

    fun compare(first: () -> InputStream, second: () -> InputStream,
                cancelled: () -> Boolean = { false }): Result {
        val buffer = ByteArray(64 * 1024)
        try {
            val a = StagedCopy.hashBounded(first,MAX_BYTES,buffer,cancelled)
            buffer.fill(0)
            val b = StagedCopy.hashBounded(second,MAX_BYTES,buffer,cancelled)
            return Result(a.bytes,b.bytes,a == b)
        } finally { buffer.fill(0) }
    }
}
