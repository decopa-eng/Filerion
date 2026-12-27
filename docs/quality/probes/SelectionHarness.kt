package com.decopa.filerion.core

fun main() {
    var checks = 0
    fun verify(value: Boolean) { check(value); checks++ }
    val entries = List(512) { DirectoryEntry("id$it", "file$it", "text/plain", 1, null) }
    val s = ExplorerSelection()
    val listing = DirectoryResult.Entries(entries, false)
    verify(!s.toggle(entries[0], listing))
    verify(s.begin(listing))
    for (entry in entries) {
        verify(!s.toggle(entry.copy(), listing))
        verify(s.toggle(entry, listing))
        verify(s.contains(entry, listing))
        verify(!s.contains(entry.copy(), listing))
    }
    verify(s.count == 512)
    for (n in 0..512) {
        val visible = entries.take(n)
        verify(s.selectVisible(visible, listing))
        verify(s.count == n)
        verify(s.invertVisible(visible, listing))
        verify(s.count == 0)
    }
    verify(s.selectVisible(entries, listing))
    verify(s.invertVisible(entries.take(16), listing))
    verify(s.count == 0)
    verify(s.toggle(entries[0], listing))
    val stale = listing.copy()
    verify(!s.clear(stale))
    verify(!s.selectVisible(entries, stale))
    verify(!s.invertVisible(listOf(entries[0].copy()), listing))
    verify(!s.selectVisible(listOf(entries[0], entries[0]), listing))
    verify(s.count == 1)
    verify(s.begin(stale))
    verify(s.count == 0)
    verify(!s.toggle(entries[0], listing))
    verify(!s.begin(DirectoryResult.Entries(entries + entries[0], false)))
    verify(!s.active(stale))
    verify(!s.begin(DirectoryResult.Entries(listOf(entries[0], entries[0].copy()), true)))
    verify(s.begin(listing))
    s.end()
    verify(!s.toggle(entries[0], listing))
    println("LOCAL_SELECTION_ASSERTIONS $checks passed")
}
