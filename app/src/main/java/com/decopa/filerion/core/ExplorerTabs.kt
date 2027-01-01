package com.decopa.filerion.core

/** Main-thread-only navigation context. No cached listing, URI grant or persisted state. */
internal data class ExplorerTab<T : Any>(
    val id: Long,
    val root: T,
    val trail: FolderTrail = FolderTrail.root(),
    val filter: String = "",
    val order: EntryOrder = EntryOrder.NAME_ASC,
    val type: EntryFilter = EntryFilter.ALL
)

internal class ExplorerTabs<T : Any> {
    private val items = ArrayList<ExplorerTab<T>>(MAX_TABS)
    private var nextId = 1L
    private var activeId: Long? = null
    val active: ExplorerTab<T>? get() = items.firstOrNull { it.id == activeId }
    val tabs: List<ExplorerTab<T>> get() = items.toList()
    val canOpen: Boolean get() = items.size < MAX_TABS && nextId < Long.MAX_VALUE

    fun open(root: T): Boolean {
        if (!canOpen) return false
        val tab = ExplorerTab(nextId++, root)
        items.add(tab)
        activeId = tab.id
        return true
    }

    /** Replacing a root also creates a fresh identity, even for equal roots. */
    fun replaceRoot(root: T): Boolean {
        val index = items.indexOfFirst { it.id == activeId }
        if (index < 0) return open(root)
        if (nextId == Long.MAX_VALUE) return false
        val tab = ExplorerTab(nextId++, root)
        items[index] = tab
        activeId = tab.id
        return true
    }

    fun switch(id: Long): Boolean {
        if (items.none { it.id == id }) return false
        activeId = id
        return true
    }

    fun close(id: Long): Boolean {
        val index = items.indexOfFirst { it.id == id }
        if (index < 0) return false
        items.removeAt(index)
        if (activeId == id) activeId = (items.getOrNull(index) ?: items.lastOrNull())?.id
        return true
    }

    private fun update(change: (ExplorerTab<T>) -> ExplorerTab<T>) {
        val index = items.indexOfFirst { it.id == activeId }
        if (index >= 0) items[index] = change(items[index])
    }

    fun navigate(trail: FolderTrail) = update { it.copy(trail = trail, filter = "", type = EntryFilter.ALL) }
    fun setFilter(filter: String) = update { it.copy(filter = EntryView.boundedQuery(filter)) }
    fun setType(type: EntryFilter) = update { it.copy(type = type) }
    fun setOrder(order: EntryOrder) = update { it.copy(order = order) }
    fun showCategory(kind: StorageKind) = update { it.copy(filter = "", type = EntryFilter.fromStorageKind(kind)) }
    fun clearFilters() = update { it.copy(filter = "", type = EntryFilter.ALL) }
    /** Observed denial invalidates query derivatives only for the exact tab
     * context that received it. Late observations cannot clear a replacement. */
    fun clearDeniedFilters(expected: ExplorerTab<T>): ExplorerTab<T>? {
        val index = items.indexOfFirst { it === expected }
        if (index < 0) return null
        if (expected.filter.isEmpty() && expected.type == EntryFilter.ALL) return expected
        val cleared = expected.copy(filter = "", type = EntryFilter.ALL)
        items[index] = cleared
        return cleared
    }

    /** Apply one folder's preferences to the exact current tab; preserve
     * the root, trail and search text, never alter other tabs. */
    fun applyFolderView(expected: ExplorerTab<T>,view: WorkspaceViewPreset.View): Boolean {
        val index = items.indexOfFirst { it === expected && it.id == activeId }
        if (index < 0) return false
        items[index] = expected.copy(order=view.order,type=view.type)
        return true
    }

    /** Apply preferences only to the exact current ordered tab instances.
     * Never create, navigate, relink or grant access to a root. */
    fun applyViewPreset(expected: List<ExplorerTab<T>>, preset: WorkspaceViewPreset): Boolean {
        if (expected.size != items.size || preset.views.size != items.size ||
            items.indices.any { items[it] !== expected[it] }) return false
        for (i in items.indices) {
            val view = preset.views[i]
            items[i] = items[i].copy(order=view.order,type=view.type)
        }
        return true
    }

    fun clear() { items.clear(); activeId = null }

    companion object { const val MAX_TABS = 8 }
}
