package com.decopa.filerion.core

import java.io.IOException

/** Version 1 cursor outcome contract. A ready cursor is only a local
 * observation, not global completeness, a version lease or mutation authority. */
internal enum class ProviderQueryState {
    READY, PARTIAL, UNAVAILABLE, INVALID;

    companion object {
        fun observe(loading: Any?,info: Any?,error: Any?): ProviderQueryState = when {
            (loading != null && loading !is Boolean) ||
                (info != null && info !is String) ||
                (error != null && error !is String) -> INVALID
            error != null -> UNAVAILABLE
            loading == true || info != null -> PARTIAL
            else -> READY
        }
    }

    fun requireReady() {
        if (this != READY) throw IOException("Provider query incomplete or unavailable")
    }

    /** Preserve the worst observation, including a failure reported only
     * before iteration or only after the last row. */
    fun combine(later: ProviderQueryState): ProviderQueryState =
        if (ordinal >= later.ordinal) this else later

    fun listing(result: DirectoryResult): DirectoryResult {
        if (result is DirectoryResult.Failure) return result
        return when (this) {
            READY -> result
            PARTIAL -> (result as DirectoryResult.Entries).copy(complete=false)
            UNAVAILABLE -> DirectoryResult.Failure(ListingFailure.UNAVAILABLE)
            INVALID -> DirectoryResult.Failure(ListingFailure.INVALID_PROVIDER_DATA)
        }
    }
}
