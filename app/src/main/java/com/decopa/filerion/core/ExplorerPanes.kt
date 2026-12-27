package com.decopa.filerion.core

/** Two stable slots backed by existing tabs, not new grants or worker ownership. */
internal data class PanePair(val first: Long, val second: Long) {
    init { require(first != second) }
    fun contains(id: Long) = id == first || id == second
    fun other(id: Long): Long? = when (id) { first -> second; second -> first; else -> null }
}

internal class ExplorerPanes {
    var enabled: Boolean = false
        private set
    private var pair: PanePair? = null
    private var lastActive: Long? = null

    fun setEnabled(value: Boolean, active: Long?, ids: List<Long>): Boolean {
        enabled = value
        return reconcile(active, ids) != null
    }

    fun reconcile(active: Long?, ids: List<Long>): PanePair? {
        if (!enabled || active == null || active !in ids ||
            ids.size !in 2..ExplorerTabs.MAX_TABS || ids.toSet().size != ids.size) {
            pair = null
            lastActive = null
            enabled = false
            return null
        }
        val old = pair
        val next = when {
            old == null -> PanePair(active, ids.first { it != active })
            old.contains(active) -> {
                val peer = old.other(active)
                if (peer in ids) old
                else if (old.first == active) PanePair(active, ids.first { it != active })
                else PanePair(ids.first { it != active }, active)
            }
            lastActive == old.second && old.first in ids -> PanePair(old.first, active)
            old.second in ids -> PanePair(active, old.second)
            old.first in ids -> PanePair(old.first, active)
            else -> PanePair(active, ids.first { it != active })
        }
        pair = next
        lastActive = active
        return next
    }

    companion object {
        // Conservative two-column threshold; compact windows stack the two panels.
        fun sideBySide(widthDp: Int): Boolean = widthDp >= 600
    }
}

/** A passive listing is advisory UI only. Exact tab instance must still match. */
internal data class PaneObservation<T : Any>(val tab: ExplorerTab<T>, val listing: DirectoryResult) {
    fun matches(current: ExplorerTab<T>?): Boolean = tab === current
}

/** Optional location hint only, never evidence of destination write authority. */
internal fun <T : Any> peerPickerHint(activeId: Long?, pair: PanePair?,
                                      current: ExplorerTab<T>?,
                                      observation: PaneObservation<T>?): ExplorerTab<T>? {
    if (activeId == null || current == null || pair?.other(activeId) != current.id ||
        observation == null || !observation.matches(current) ||
        observation.listing !is DirectoryResult.Entries) return null
    return current
}
