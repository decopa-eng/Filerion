package com.decopa.filerion.core

/**
 * On-demand, fixed-schema support report. Only typed coarse state is admitted;
 * no paths, names, identifiers, counts of user files, exception text, keys,
 * timestamps, provider metadata, journal contents, or arbitrary fields.
 * No persistence, logging, telemetry, or claim of device/product acceptance.
 * An exact preview is consumed once, only after explicit approval.
 */
internal class RedactedDiagnostics {
    enum class Listing { NOT_OBSERVED, COMPLETE, PARTIAL, DENIED, CANCELLED, UNAVAILABLE, INVALID }
    enum class Notice { NONE, PRESENT }
    data class State(val listing: Listing,val screenProtected: Boolean,
                     val recentRecording: Boolean,val notice: Notice)
    class Preview internal constructor(internal val text: String)
    private var current: Preview? = null

    fun preview(state: State): Preview {
        val text = listOf(
            "FILERION diagnostic schema 1",
            "scope=explorer_current_ui_only",
            "listing=${state.listing.name}",
            "screen_protection=${if (state.screenProtected) "REQUESTED" else "DISABLED"}",
            "recent_recording=${if (state.recentRecording) "ENABLED" else "DISABLED"}",
            "notice=${state.notice.name}",
            "runtime_security_verification=NOT_OBSERVED",
            "os_provider_logs=NOT_INSPECTED",
            "product_acceptance=NOT_ASSESSED"
        ).joinToString("\n")
        check(text.length <= MAX_CHARS)
        return Preview(text).also { current = it }
    }

    fun clear() { current = null }

    fun approve(expected: Preview): String? {
        if (current !== expected) return null
        current = null
        return expected.text
    }

    companion object {
        const val MAX_CHARS = 512
        /** Reduce listing observation without inspecting any entry or identifier. */
        fun listing(result: DirectoryResult?): Listing = when (result) {
            null -> Listing.NOT_OBSERVED
            is DirectoryResult.Entries -> if (result.complete) Listing.COMPLETE else Listing.PARTIAL
            is DirectoryResult.Failure -> when (result.reason) {
                ListingFailure.DENIED -> Listing.DENIED
                ListingFailure.CANCELLED -> Listing.CANCELLED
                ListingFailure.UNAVAILABLE -> Listing.UNAVAILABLE
                ListingFailure.INVALID_PROVIDER_DATA -> Listing.INVALID
            }
        }
    }
}
