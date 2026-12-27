package com.decopa.filerion.core

/** Host-only feasibility model; not production UI, URI authorization or a provider adapter. */
private class ExplorerSession {
    private data class Tab(val id: Long, val root: String, var trail: FolderTrail = FolderTrail.root())
    private val tabs = mutableListOf<Tab>()
    private var nextId = 1L
    private var active: Tab? = null
    private var pending: Any? = null
    private var snapshot: DirectoryResult.Entries? = null
    private val selected = linkedSetOf<String>()
    val activeId get() = active?.id
    val activeRoot get() = active?.root
    val folderId get() = active?.trail?.currentId
    val tabCount get() = tabs.size
    val selection get() = snapshot?.entries?.filter { it.documentId in selected }.orEmpty()

    private fun invalidate() { pending = null; snapshot = null; selected.clear() }
    fun open(root: String): Long? {
        if (tabs.size >= 8 || root.isBlank() || root.length > 4096 || nextId == Long.MAX_VALUE) return null
        val tab = Tab(nextId++, root)
        tabs.add(tab); active = tab; invalidate()
        return tab.id
    }
    fun switch(id: Long): Boolean {
        val tab = tabs.firstOrNull { it.id == id } ?: return false
        if (active !== tab) { active = tab; invalidate() }
        return true
    }
    fun close(id: Long): Boolean {
        val index = tabs.indexOfFirst { it.id == id }
        if (index < 0) return false
        val removed = tabs.removeAt(index)
        if (active === removed) { active = tabs.getOrNull(index) ?: tabs.lastOrNull(); invalidate() }
        return true
    }
    fun request(): Any? {
        if (active == null) return null
        invalidate()
        return Any().also { pending = it }
    }
    fun publish(token: Any, result: DirectoryResult): Boolean {
        if (pending !== token || active == null) return false
        pending = null
        if (result !is DirectoryResult.Entries || result.entries.size > DirectoryListing.MAX_ENTRIES ||
            result.entries.map { it.documentId }.toSet().size != result.entries.size) return false
        snapshot = result
        return true
    }
    fun toggle(entry: DirectoryEntry, observed: DirectoryResult.Entries): Boolean {
        if (snapshot !== observed || observed.entries.none { it === entry }) return false
        if (!selected.remove(entry.documentId)) selected.add(entry.documentId)
        return true
    }
    fun selectVisible(visible: List<DirectoryEntry>, observed: DirectoryResult.Entries): Boolean {
        if (snapshot !== observed || visible.size > observed.entries.size ||
            visible.any { item -> observed.entries.none { it === item } }) return false
        selected.clear(); selected.addAll(visible.map { it.documentId })
        return true
    }
    fun enter(entry: DirectoryEntry, observed: DirectoryResult.Entries): Boolean {
        val tab = active ?: return false
        if (snapshot !== observed) return false
        val next = tab.trail.enter(entry, observed) ?: return false
        tab.trail = next; invalidate(); return true
    }
    fun up(): Boolean {
        val tab = active ?: return false
        tab.trail = tab.trail.up() ?: return false
        invalidate(); return true
    }
    fun pause() = invalidate()
}

fun main() {
    var checks = 0
    fun verify(condition: Boolean) { check(condition); checks++ }
    fun file(id: String) = DirectoryEntry(id, id, "text/plain", 1, null)
    fun folder(id: String) = DirectoryEntry(id, id, "vnd.android.document/directory", null, null)
    fun listing(vararg entries: DirectoryEntry, complete: Boolean = true) = DirectoryResult.Entries(entries.toList(), complete)
    val s = ExplorerSession()
    verify(s.request() == null)
    verify(s.open("") == null)
    val a = requireNotNull(s.open("root-A"))
    val first = file("same-id")
    val dir = folder("child")
    val listA = listing(first, dir)
    val old = requireNotNull(s.request())
    val fresh = requireNotNull(s.request())
    verify(!s.publish(old, listA))
    verify(s.publish(fresh, listA))
    verify(!s.publish(fresh, listA))
    verify(!s.toggle(first.copy(), listA))
    verify(s.toggle(first, listA))
    verify(s.selection.single() === first)
    verify(!s.selectVisible(listOf(first.copy()), listA))
    verify(s.selection.single() === first)
    verify(s.enter(dir, listA))
    verify(s.folderId == "child" && s.selection.isEmpty())
    verify(!s.toggle(first, listA))
    val pendingA = requireNotNull(s.request())
    val b = requireNotNull(s.open("root-B"))
    verify(s.activeRoot == "root-B" && s.folderId == null)
    verify(!s.publish(pendingA, listA))
    val second = file("same-id")
    val listB = listing(second, complete = false)
    verify(s.publish(requireNotNull(s.request()), listB))
    verify(!s.toggle(first, listB))
    verify(!s.toggle(second, listA))
    verify(s.selectVisible(listOf(second), listB))
    verify(s.selection.single() === second)
    verify(s.switch(a))
    verify(s.activeRoot == "root-A" && s.folderId == "child" && s.selection.isEmpty())
    verify(!s.toggle(first, listA))
    verify(s.up() && s.folderId == null)
    verify(!s.up())
    verify(s.switch(b))
    verify(s.folderId == null && s.selection.isEmpty())
    val beforePause = requireNotNull(s.request())
    s.pause()
    verify(!s.publish(beforePause, listB))
    val duplicate = listing(second, second.copy())
    val bad = requireNotNull(s.request())
    verify(!s.publish(bad, duplicate))
    verify(!s.publish(bad, listB))
    verify(!s.publish(requireNotNull(s.request()), DirectoryResult.Failure(ListingFailure.DENIED)))
    verify(!s.publish(requireNotNull(s.request()), DirectoryResult.Entries(List(513) { file("id$it") }, true)))
    val entries = List(512) { file("id$it") }
    val full = DirectoryResult.Entries(entries, false)
    verify(s.publish(requireNotNull(s.request()), full))
    verify(s.selectVisible(entries.take(7), full) && s.selection.size == 7)
    verify(s.selectVisible(entries, full) && s.selection.size == 512)
    verify(s.toggle(entries[0], full) && s.selection.size == 511)
    verify(s.close(a) && s.activeId == b && s.selection.size == 511)
    repeat(7) { verify(s.open("root-$it") != null) }
    verify(s.tabCount == 8 && s.open("overflow") == null)
    val closing = requireNotNull(s.activeId)
    val late = requireNotNull(s.request())
    verify(s.close(closing))
    verify(!s.publish(late, full))
    verify(!s.switch(closing))
    verify(!s.close(closing))
    val replacement = requireNotNull(s.open("new-root"))
    verify(replacement != closing && s.tabCount == 8)
    while (s.activeId != null) verify(s.close(requireNotNull(s.activeId)))
    verify(s.tabCount == 0 && s.request() == null && s.selection.isEmpty())
    println("EXPLORER_PROBE_ASSERTIONS $checks passed")
}
