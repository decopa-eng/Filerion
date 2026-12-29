package com.decopa.filerion.core

/** Versioned, bounded view preferences only. No root identifiers, names,
 * query text, authority, history, credentials or automatic restoration. */
internal class WorkspaceViewPreset private constructor(views: List<View>) {
    data class View(val order: EntryOrder, val type: EntryFilter)
    val views: List<View> = java.util.Collections.unmodifiableList(ArrayList(views))

    fun encode(): String = "1|" + views.joinToString("|") { it.order.name + ":" + it.type.name }

    companion object {
        private const val MAX_CHARS = 512

        fun <T : Any> capture(tabs: List<ExplorerTab<T>>): WorkspaceViewPreset? =
            if (tabs.size in 1..ExplorerTabs.MAX_TABS)
                WorkspaceViewPreset(tabs.map { View(it.order,it.type) }) else null

        fun decode(value: String): WorkspaceViewPreset? {
            if (value.length !in 3..MAX_CHARS) return null
            val fields = value.split('|')
            if (fields.firstOrNull() != "1" || fields.size !in 2..ExplorerTabs.MAX_TABS+1)
                return null
            val views = ArrayList<View>(fields.size-1)
            for (field in fields.drop(1)) {
                val parts = field.split(':')
                if (parts.size != 2) return null
                val order = EntryOrder.entries.firstOrNull { it.name == parts[0] } ?: return null
                val type = EntryFilter.entries.firstOrNull { it.name == parts[1] } ?: return null
                views.add(View(order,type))
            }
            return WorkspaceViewPreset(views)
        }
    }
}
