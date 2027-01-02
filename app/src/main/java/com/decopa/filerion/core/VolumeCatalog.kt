package com.decopa.filerion.core

/** Advisory OS storage snapshot; labels and hints are never authority. */
internal object VolumeCatalog {
    const val MAX_ROWS = 32
    enum class State { MOUNTED, READ_ONLY, UNAVAILABLE, UNKNOWN }
    data class Row<T : Any>(val label: String,val state: State,val primary: Boolean,
                            val removable: Boolean,val hint: T?) {
        val selectable get() = state == State.MOUNTED || state == State.READ_ONLY
    }
    class Snapshot<T : Any>(private val generation: Any, rows: List<Row<T>>,val complete: Boolean) {
        init { require(rows.size <= MAX_ROWS) }
        val rows: List<Row<T>> = java.util.Collections.unmodifiableList(rows.toList())
        fun select(row: Row<T>,current: Any): Row<T>? =
            row.takeIf { current === generation && row.selectable && rows.any { it === row } }
    }
}

/** Cross-thread session generation; invalidation is irreversible for old
 * requests even if the provider later reports the same URI or grant. */
internal class StorageSessionGeneration {
    @Volatile private var generation: Any = Any()
    fun capture(): Any = generation
    fun current(token: Any): Boolean = token === generation
    fun invalidate() { generation = Any() }
}
