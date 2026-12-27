package com.decopa.filerion.core

// ExplorerTabs needs the order enum; no sorting logic is exercised in this probe.
enum class EntryOrder { NAME_ASC, NAME_DESC, SIZE_DESC, MODIFIED_DESC }

fun main() {
    var checks = 0
    fun verify(ok: Boolean) { check(ok); checks++ }
    val entries = List(512) { DirectoryEntry("id$it", "file$it", "text/plain", 1, null) }
    val listing = DirectoryResult.Entries(entries, false)
    val selection = ExplorerSelection()
    verify(selection.begin(listing))
    for (entry in entries) {
        verify(selection.clear(listing))
        verify(selection.toggle(entry, listing))
        verify(selection.singleVisible(entries, listing) === entry)
        verify(selection.singleVisible(listOf(entry), listing) === entry)
        verify(selection.singleVisible(emptyList(), listing) == null)
        verify(selection.singleVisible(listOf(entry.copy()), listing) == null)
        verify(selection.singleVisible(listOf(entry, entry), listing) == null)
        verify(selection.singleVisible(entries, listing.copy()) == null)
        val other = entries[(entries.indexOf(entry) + 1) % entries.size]
        verify(selection.toggle(other, listing))
        verify(selection.singleVisible(entries, listing) == null)
    }
    selection.end()
    verify(selection.singleVisible(entries, listing) == null)
    for (active in 1L..8L) for (peer in 1L..8L) {
        if (active == peer) continue
        val tab = ExplorerTab(peer, "root")
        val observation = PaneObservation(tab, listing)
        for (pair in listOf(PanePair(active, peer), PanePair(peer, active))) {
            verify(peerPickerHint(active, pair, tab, observation) === tab)
            verify(peerPickerHint(peer, pair, tab, observation) == null)
            verify(peerPickerHint(active, pair, tab.copy(), observation) == null)
            verify(peerPickerHint(active, pair, tab, null) == null)
            verify(peerPickerHint(active, pair, null, observation) == null)
            for (failure in ListingFailure.entries) {
                verify(peerPickerHint(active, pair, tab, PaneObservation(tab, DirectoryResult.Failure(failure))) == null)
            }
        }
    }
    println("LOCAL_COPY_UX_ASSERTIONS $checks passed")
}
