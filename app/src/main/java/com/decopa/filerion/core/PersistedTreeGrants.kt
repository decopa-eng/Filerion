package com.decopa.filerion.core

/** System-owned persisted permission observations. Not a saved locator,
 * version, provider liveness or permission lease. */
internal object PersistedTreeGrants {
    const val MAX_ROWS = 32
    data class Row<T : Any>(val root: T,val read: Boolean,val write: Boolean,val persistedTime: Long)
    data class Snapshot<T : Any>(val rows: List<Row<T>>,val complete: Boolean)

    fun <T : Any> observe(rows: List<Row<T>>): Snapshot<T> {
        val visible = rows.take(MAX_ROWS)
        require(visible.map { it.root }.toSet().size == visible.size)
        return Snapshot(java.util.Collections.unmodifiableList(visible.toList()),rows.size <= MAX_ROWS)
    }

    fun <T : Any> current(row: Row<T>,snapshot: Snapshot<T>): Boolean =
        snapshot.rows.count { it.root == row.root } == 1 && snapshot.rows.any { it == row }

    fun mayPersist(explicit: Boolean,readResult: Boolean,persistableResult: Boolean,granted: Boolean): Boolean =
        explicit && readResult && persistableResult && granted

    fun <T : Any> mayOpen(row: Row<T>,snapshot: Snapshot<T>,granted: Boolean): Boolean =
        row.read && current(row,snapshot) && granted
}
