package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class FolderViewSettingsTest {
    private fun folder(id: String,name: String) = DirectoryEntry(id,name,"vnd.android.document/directory",null,null)
    private fun enter(trail: FolderTrail,row: DirectoryEntry) =
        requireNotNull(trail.enter(row,DirectoryResult.Entries(listOf(row),true)))

    @Test fun exactOpaqueScopeAndIndependentViewsSurviveSerialization() {
        val root = FolderTrail.root()
        val a = enter(root,folder("a:b","same"))
        val b = enter(root,folder("a","same"))
        val c = enter(b,folder("b","same"))
        val ka = FolderViewSettings.identity("root",a)
        val kb = FolderViewSettings.identity("root",b)
        assertNotEquals(ka,kb)
        assertNotEquals(ka,FolderViewSettings.identity("root",c))
        assertNotEquals(ka,FolderViewSettings.identity("other",a))
        assertEquals(ka,FolderViewSettings.identity("root",enter(root,folder("a:b","renamed"))))
        assertNotEquals(FolderViewSettings.identity("root",enter(root,folder("\uD800","x"))),
            FolderViewSettings.identity("root",enter(root,folder("?","x"))))
        val first = WorkspaceViewPreset.View(EntryOrder.SIZE_DESC,EntryFilter.IMAGE)
        val second = WorkspaceViewPreset.View(EntryOrder.NAME_DESC,EntryFilter.FILES)
        val saved = requireNotNull(requireNotNull(FolderViewSettings.empty().with(ka,first)).with(kb,second))
        val encoded = saved.encode()
        assertFalse(encoded.contains("a:b"))
        val decoded = requireNotNull(FolderViewSettings.decode(encoded))
        assertEquals(first,decoded.get(ka))
        assertEquals(second,decoded.get(kb))
        assertNull(decoded.without(ka).get(ka))
        assertNull(FolderViewSettings.decode(encoded+"|"+encoded.substringAfter('|').substringBefore('|')))
        var full = FolderViewSettings.empty()
        for (i in 0 until FolderViewSettings.MAX_FOLDERS) {
            full = requireNotNull(full.with(FolderViewSettings.identity("root"+i,root),first))
        }
        assertNotNull(FolderViewSettings.decode(full.encode()))
        assertNull(full.with(ka,second))
    }

    @Test fun applyOnlyExactActiveTabWithoutChangingLocationOrSearch() {
        val tabs = ExplorerTabs<String>()
        assertTrue(tabs.open("root"))
        tabs.navigate(enter(FolderTrail.root(),folder("a","same")))
        tabs.setFilter("literal")
        val original = requireNotNull(tabs.active)
        assertTrue(tabs.open("other"))
        val other = requireNotNull(tabs.active)
        val view = WorkspaceViewPreset.View(EntryOrder.SIZE_DESC,EntryFilter.IMAGE)
        assertFalse(tabs.applyFolderView(original,view))
        assertTrue(tabs.switch(original.id))
        assertTrue(tabs.applyFolderView(original,view))
        val current = requireNotNull(tabs.active)
        assertSame(original.trail,current.trail)
        assertEquals("literal",current.filter)
        assertEquals(view.order,current.order)
        assertEquals(view.type,current.type)
        assertSame(other,tabs.tabs.last())
        assertFalse(tabs.applyFolderView(original,view))
    }
}
