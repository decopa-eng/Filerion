package com.decopa.filerion.core

fun main() {
    var checks = 0
    fun verify(value: Boolean) { check(value); checks++ }
    val tabs = ExplorerTabs<String>()
    verify(tabs.active == null)
    tabs.navigate(FolderTrail.root())
    tabs.setFilter("ignored")
    verify(tabs.tabs.isEmpty())
    val ids = mutableListOf<Long>()
    val trails = mutableListOf<FolderTrail>()
    val epoch = RequestEpoch()
    repeat(8) { i ->
        verify(tabs.open("root-${i % 2}"))
        ids.add(tabs.active!!.id)
        val entry = DirectoryEntry("child", "folder-$i", "vnd.android.document/directory", null, null)
        val trail = requireNotNull(FolderTrail.root().enter(entry, DirectoryResult.Entries(listOf(entry), true)))
        trails.add(trail)
        tabs.navigate(trail)
        tabs.setFilter("query-$i")
        tabs.setOrder(EntryOrder.entries[i % 4])
    }
    verify(ids.toSet().size == 8)
    verify(!tabs.canOpen && !tabs.open("overflow"))
    repeat(8) { i ->
        val token = epoch.begin()
        epoch.invalidate()
        verify(tabs.switch(ids[i]))
        verify(!epoch.isCurrent(token))
        verify(tabs.active!!.root == "root-${i % 2}")
        verify(tabs.active!!.trail === trails[i])
        verify(tabs.active!!.filter == "query-$i")
        verify(tabs.active!!.order == EntryOrder.entries[i % 4])
    }
    val snapshot = tabs.tabs
    tabs.setFilter("x".repeat(300))
    verify(tabs.active!!.filter.length == 256)
    verify(snapshot.last().filter == "query-7")
    verify(tabs.replaceRoot("root-1"))
    verify(!tabs.switch(ids.last()))
    verify(tabs.active!!.trail.depth == 0 && tabs.active!!.filter.isEmpty())
    verify(tabs.active!!.order == EntryOrder.NAME_ASC)
    val current = tabs.active!!
    verify(tabs.close(ids[0]))
    verify(tabs.active === current)
    verify(tabs.close(current.id))
    verify(tabs.active!!.id == ids[6])
    verify(!tabs.close(current.id))
    tabs.clear()
    verify(tabs.active == null && tabs.tabs.isEmpty())
    verify(tabs.open("new"))
    verify(tabs.active!!.id > current.id)
    println("LOCAL_TABS_ASSERTIONS $checks passed")
}
