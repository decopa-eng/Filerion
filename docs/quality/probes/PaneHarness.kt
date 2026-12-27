package com.decopa.filerion.core

// Only the enum used by ExplorerTabs; ordering implementation is not under test.
enum class EntryOrder { NAME_ASC, NAME_DESC, SIZE_DESC, MODIFIED_DESC }

fun main() {
    var checks = 0
    fun verify(ok: Boolean) { check(ok); checks++ }
    for (n in 2..8) {
        val ids = (1L..n.toLong()).toList()
        for (active in ids) {
            val p = ExplorerPanes()
            verify(p.setEnabled(true, active, ids))
            val start = requireNotNull(p.reconcile(active, ids))
            verify(start.first == active && start.second != active)
            verify(p.reconcile(start.second, ids) == start)
            verify(p.reconcile(active, ids) == start)
            for (candidate in ids) {
                val next = requireNotNull(p.reconcile(candidate, ids))
                verify(next.contains(candidate) && next.other(candidate) in ids)
                verify(next.first != next.second)
                verify(p.reconcile(candidate, ids) == next)
                val peer = requireNotNull(next.other(candidate))
                val remaining = ids.filter { it != peer }
                val after = p.reconcile(candidate, remaining)
                verify(if (remaining.size < 2) after == null && !p.enabled else after != null && after.contains(candidate) && after.other(candidate) in remaining)
                p.setEnabled(true, candidate, ids)
            }
        }
    }
    val tabs = ExplorerTabs<String>()
    tabs.open("same")
    val original = requireNotNull(tabs.active)
    val observation = PaneObservation(original, DirectoryResult.Entries(emptyList(), true))
    verify(observation.matches(original))
    verify(!observation.matches(original.copy()))
    tabs.setFilter("new")
    verify(!observation.matches(tabs.active))
    tabs.open("same")
    verify(!observation.matches(tabs.active))
    verify(!observation.matches(null))
    verify(!ExplorerPanes.sideBySide(599))
    verify(ExplorerPanes.sideBySide(600))
    println("LOCAL_PANES_ASSERTIONS $checks passed")
}
