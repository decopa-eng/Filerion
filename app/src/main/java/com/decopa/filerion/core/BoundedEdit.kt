package com.decopa.filerion.core

/** Reject oversized edits atomically; preserve previous text and require acknowledgement. */
internal class BoundedEdit(private val maximum: Int) {
    init { require(maximum in 1..TextDraftPolicy.MAX_CHARS) }
    var rejected: Boolean = false
        private set

    fun filter(inserted: Int, destination: CharSequence, start: Int, end: Int): CharSequence? {
        require(inserted >= 0 && start in 0..destination.length && end in start..destination.length)
        val remaining = destination.length - (end-start)
        if (remaining <= maximum && inserted <= maximum-remaining) return null
        rejected = true
        return destination.subSequence(start,end)
    }

    fun acknowledge() { rejected = false }
}
