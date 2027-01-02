package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class ExplorerTabsTest {
    @Test fun emptyStateAndFirstRoot() {
        val tabs = ExplorerTabs<String>()
        assertNull(tabs.active)
        assertTrue(tabs.tabs.isEmpty())
        assertTrue(tabs.replaceRoot("root"))
        assertEquals("root", tabs.active?.root)
        assertEquals(0, tabs.active?.trail?.depth)
    }

    @Test fun separateTabContextsPreserved() {
        val tabs = ExplorerTabs<String>()
        tabs.open("a")
        val a = tabs.active!!.id
        val folder = DirectoryEntry("child", "Child", "vnd.android.document/directory", null, null)
        val trail = requireNotNull(FolderTrail.root().enter(folder, DirectoryResult.Entries(listOf(folder), true)))
        tabs.navigate(trail)
        tabs.setFilter("query")
        tabs.setType(EntryFilter.IMAGE)
        tabs.setOrder(EntryOrder.SIZE_DESC)
        tabs.open("b")
        assertEquals("", tabs.active?.filter)
        assertEquals(EntryOrder.NAME_ASC, tabs.active?.order)
        assertEquals(EntryFilter.ALL, tabs.active?.type)
        assertTrue(tabs.switch(a))
        assertSame(trail, tabs.active?.trail)
        assertEquals("query", tabs.active?.filter)
        assertEquals(EntryFilter.IMAGE, tabs.active?.type)
        assertEquals(EntryOrder.SIZE_DESC, tabs.active?.order)
    }

    @Test fun equalRootsHaveDistinctTabIdentities() {
        val tabs = ExplorerTabs<String>()
        tabs.open("a")
        val first = tabs.active!!.id
        tabs.open("a")
        assertNotEquals(first, tabs.active!!.id)
        assertEquals(2, tabs.tabs.size)
    }

    @Test fun replaceResetsContextAndRejectsOldId() {
        val tabs = ExplorerTabs<String>()
        tabs.open("a")
        val old = tabs.active!!.id
        tabs.setFilter("old")
        tabs.setOrder(EntryOrder.MODIFIED_DESC)
        assertTrue(tabs.replaceRoot("a"))
        assertFalse(tabs.switch(old))
        assertEquals("", tabs.active?.filter)
        assertEquals(EntryOrder.NAME_ASC, tabs.active?.order)
        assertEquals(1, tabs.tabs.size)
    }

    @Test fun capacityDoesNotEvictExistingTabs() {
        val tabs = ExplorerTabs<Int>()
        repeat(ExplorerTabs.MAX_TABS) { assertTrue(tabs.open(it)) }
        val before = tabs.tabs
        assertFalse(tabs.canOpen)
        assertFalse(tabs.open(100))
        assertEquals(before, tabs.tabs)
        assertTrue(tabs.replaceRoot(100))
        assertEquals(ExplorerTabs.MAX_TABS, tabs.tabs.size)
    }

    @Test fun closeActiveSelectsAdjacentTab() {
        val tabs = ExplorerTabs<String>()
        listOf("a","b","c").forEach { tabs.open(it) }
        val b = tabs.tabs[1].id
        tabs.switch(b)
        tabs.close(b)
        assertEquals("c", tabs.active?.root)
        tabs.close(tabs.active!!.id)
        assertEquals("a", tabs.active?.root)
        tabs.close(tabs.active!!.id)
        assertNull(tabs.active)
    }

    @Test fun closeInactivePreservesActiveContext() {
        val tabs = ExplorerTabs<String>()
        tabs.open("a")
        val old = tabs.active!!.id
        tabs.open("b")
        val active = tabs.active
        tabs.close(old)
        assertSame(active, tabs.active)
    }

    @Test fun unknownIdsHaveNoEffect() {
        val tabs = ExplorerTabs<String>()
        tabs.open("a")
        val active = tabs.active
        assertFalse(tabs.switch(-1))
        assertFalse(tabs.close(-1))
        assertSame(active, tabs.active)
    }

    @Test fun navigationResetsFilterButNotOrder() {
        val tabs = ExplorerTabs<String>()
        tabs.open("a")
        tabs.setFilter("x")
        tabs.setType(EntryFilter.VIDEO)
        tabs.setOrder(EntryOrder.NAME_DESC)
        tabs.navigate(FolderTrail.root())
        assertEquals("", tabs.active?.filter)
        assertEquals(EntryOrder.NAME_DESC, tabs.active?.order)
        assertEquals(EntryFilter.ALL, tabs.active?.type)
    }

    @Test fun filterBoundAndSnapshotIsolation() {
        val tabs = ExplorerTabs<String>()
        tabs.open("a")
        val before = tabs.tabs
        tabs.setFilter("x".repeat(400))
        assertEquals(EntryView.MAX_QUERY_CHARS+1, tabs.active?.filter?.length)
        assertTrue(EntryView.select(listOf(DirectoryEntry("id","x".repeat(256),"text/plain",null,null)),
            requireNotNull(tabs.active).filter,EntryOrder.NAME_ASC).isEmpty())
        assertEquals("", before.single().filter)
    }

    @Test fun clearAndReopenNeverReuseIds() {
        val tabs = ExplorerTabs<String>()
        tabs.open("a")
        val id = tabs.active!!.id
        tabs.clear()
        assertNull(tabs.active)
        tabs.open("a")
        assertTrue(tabs.active!!.id > id)
    }

    @Test fun workspaceViewPresetContainsOnlyBoundedPreferencesAndAppliesToExactTabs() {
        val tabs = ExplorerTabs<String>()
        tabs.open("private-root")
        tabs.setFilter("private-query")
        tabs.setOrder(EntryOrder.SIZE_DESC)
        tabs.setType(EntryFilter.IMAGE)
        tabs.open("second-root")
        tabs.setOrder(EntryOrder.MODIFIED_ASC)
        val preset = requireNotNull(WorkspaceViewPreset.capture(tabs.tabs))
        val encoded = preset.encode()
        assertEquals("1|SIZE_DESC:IMAGE|MODIFIED_ASC:ALL",encoded)
        val decoded = requireNotNull(WorkspaceViewPreset.decode(encoded))
        assertEquals(encoded,decoded.encode())
        for (bad in listOf("", "2|NAME_ASC:ALL", "1|NAME_ASC:ALL|",
            "1|NAME_ASC:ALL:secret", "1|name_asc:ALL", "1|NAME_ASC:UNKNOWN_TYPE",
            "1|"+"NAME_ASC:ALL|".repeat(8)+"NAME_ASC:ALL", "x".repeat(513)))
            assertNull(WorkspaceViewPreset.decode(bad))
        assertNull(WorkspaceViewPreset.capture(emptyList<ExplorerTab<String>>()))
        val before = tabs.tabs
        tabs.setOrder(EntryOrder.NAME_ASC)
        assertFalse(tabs.applyViewPreset(before,decoded))
        assertEquals(EntryOrder.NAME_ASC,tabs.active?.order)
        val current = tabs.tabs
        assertTrue(tabs.applyViewPreset(current,decoded))
        assertEquals(EntryOrder.MODIFIED_ASC,tabs.active?.order)
        assertEquals("private-query",tabs.tabs.first().filter)
        assertEquals(current.map { it.root },tabs.tabs.map { it.root })
        assertEquals(current.map { it.id },tabs.tabs.map { it.id })
        tabs.close(tabs.active!!.id)
        assertFalse(tabs.applyViewPreset(tabs.tabs,decoded))
    }

    @Test fun workspaceViewPresetFileRejectsTruncationOversizeAndUntrustedFields() {
        val valid = "1|SIZE_DESC:IMAGE|NAME_ASC:ALL"
        val bytes = valid.toByteArray(Charsets.US_ASCII)
        val entry = DirectoryEntry("id",WorkspaceViewPreset.FILE_NAME,"text/plain",bytes.size.toLong(),null)
        val listing = DirectoryResult.Entries(listOf(entry),false)
        assertTrue(WorkspaceViewPreset.eligible(entry,listing))
        assertFalse(WorkspaceViewPreset.eligible(entry.copy(),listing))
        assertFalse(WorkspaceViewPreset.eligible(entry,DirectoryResult.Entries(listOf(entry,entry.copy()),true)))
        for (name in listOf("workspace.filerion-views (1).txt","other.FILERION-VIEWS (123).TXT",
            "renamed.filerion-views.txt")) {
            val renamed = entry.copy(displayName=name)
            assertTrue(WorkspaceViewPreset.eligible(renamed,DirectoryResult.Entries(listOf(renamed),true)))
        }
        for (name in listOf("workspace.filerion-views (0).txt","workspace.filerion-views (01).txt",
            "workspace.filerion-views ().txt","workspace.filerion-views (x).txt",
            "workspace.filerion-views (12345678901).txt","workspace.filerion-views (1).txt.exe",
            "workspace.txt")) {
            val renamed = entry.copy(displayName=name)
            assertFalse(WorkspaceViewPreset.eligible(renamed,DirectoryResult.Entries(listOf(renamed),true)))
        }
        assertEquals(valid,WorkspaceViewPreset.read({ java.io.ByteArrayInputStream(bytes) },null).encode())
        assertEquals(valid,WorkspaceViewPreset.read({ java.io.ByteArrayInputStream(bytes) },bytes.size.toLong()).encode())
        fun reject(payload: ByteArray, length: Long?, cancelOnClose: Boolean = false) {
            var closed = false
            try {
                WorkspaceViewPreset.read({ object : java.io.ByteArrayInputStream(payload) {
                    override fun close() { closed = true; super.close() }
                } },length) { cancelOnClose && closed }
                fail("Invalid view preset accepted")
            } catch (_: java.io.IOException) { }
            assertTrue(closed)
        }
        reject(bytes,bytes.size.toLong()-1)
        reject(bytes,bytes.size.toLong()+1)
        reject(bytes,null,true)
        for (bad in listOf("1|NAME_ASC:ALL|token:secret","1|NAME_ASC:ALL\n",
            "1|NAME_ASC:ALL|","1|NAME_ASC:ALL|profile:other","x".repeat(513)))
            reject(bad.toByteArray(Charsets.UTF_8),null)
        reject(bytes+byteArrayOf(0),null)
        reject(bytes+byteArrayOf(0xff.toByte()),null)
        var opened = false
        try {
            WorkspaceViewPreset.read({ opened = true; java.io.ByteArrayInputStream(bytes) },513)
            fail("Oversized declared length accepted")
        } catch (_: java.io.IOException) { }
        assertFalse(opened)
    }

    @Test fun rootViewPresetMatchesExactReopenedRootsWithoutOrderFallback() {
        val original = ExplorerTabs<String>()
        original.open("content://provider/tree/private-a")
        original.setOrder(EntryOrder.SIZE_DESC)
        original.setType(EntryFilter.IMAGE)
        original.open("content://provider/tree/private-b")
        original.setOrder(EntryOrder.MODIFIED_ASC)
        val preset = requireNotNull(RootViewPreset.capture(original.tabs) { it })
        val encoded = preset.encode()
        assertFalse(encoded.contains("content"))
        assertFalse(encoded.contains("private"))
        val restored = requireNotNull(RootViewPreset.decode(encoded))
        val reopened = ExplorerTabs<String>()
        reopened.open("content://provider/tree/private-b")
        reopened.open("content://provider/tree/private-a")
        val before = reopened.tabs
        val matched = requireNotNull(restored.match(before) { it })
        assertTrue(reopened.applyViewPreset(before,matched))
        assertEquals(EntryOrder.MODIFIED_ASC,reopened.tabs[0].order)
        assertEquals(EntryOrder.SIZE_DESC,reopened.tabs[1].order)
        assertEquals(EntryFilter.IMAGE,reopened.tabs[1].type)
        assertEquals(before.map { it.root },reopened.tabs.map { it.root })
        reopened.replaceRoot("content://different/tree/private-a")
        assertNull(restored.match(reopened.tabs) { it })
        reopened.replaceRoot("content://provider/tree/private-b")
        assertNull(restored.match(reopened.tabs) { it })
        assertNull(RootViewPreset.capture(reopened.tabs) { it })
        val fields=encoded.split('|')
        assertNull(RootViewPreset.decode("1|"+fields[1]+"|"+fields[1]))
        assertNull(RootViewPreset.decode(encoded+"|token:secret"))
        assertNull(RootViewPreset.decode("2"+encoded.drop(1)))
        assertNull(RootViewPreset.decode("x".repeat(1025)))
        val folder=DirectoryEntry("child","child","vnd.android.document/directory",null,null)
        original.navigate(requireNotNull(FolderTrail.root().enter(folder,DirectoryResult.Entries(listOf(folder),true))))
        assertNull(RootViewPreset.capture(original.tabs) { it })
        assertNull(restored.match(original.tabs) { it })
    }

    @Test fun storedViewPreferenceAbsenceCorruptionAndScopeMismatchAreDistinct() {
        val tabs = ExplorerTabs<String>()
        tabs.open("private-root")
        tabs.setOrder(EntryOrder.SIZE_DESC)
        val valid = requireNotNull(WorkspaceViewPreset.capture(tabs.tabs)).encode()
        val root = requireNotNull(RootViewPreset.capture(tabs.tabs) { it }).encode()
        assertNull(WorkspaceViewPreset.readStored(null))
        assertNull(RootViewPreset.readStored(null))
        assertEquals(valid,WorkspaceViewPreset.readStored(valid)?.encode())
        assertEquals(root,RootViewPreset.readStored(root)?.encode())
        val before = tabs.tabs
        fun reject(action: () -> Unit) {
            try { action(); fail("Corrupt stored preference accepted") }
            catch (e: java.io.IOException) {
                assertEquals("Invalid stored view preferences",e.message)
                assertNull(e.cause)
            }
            assertEquals(before,tabs.tabs)
        }
        for (bad in listOf("", "2|NAME_ASC:ALL", valid+"|token:secret", valid+"|",
            "x".repeat(513))) reject { WorkspaceViewPreset.readStored(bad) }
        for (bad in listOf("", "2"+root.drop(1), root+"|token:secret", root+"|",
            "x".repeat(1025))) reject { RootViewPreset.readStored(bad) }
        val different = ExplorerTabs<String>()
        different.open("other-root")
        assertNull(RootViewPreset.readStored(root)?.match(different.tabs) { it })
        assertEquals(before,tabs.tabs)
    }

    @Test fun emptyUpdatesDoNotCreateImplicitRoot() {
        val tabs = ExplorerTabs<String>()
        tabs.navigate(FolderTrail.root())
        tabs.setFilter("a")
        tabs.setOrder(EntryOrder.SIZE_DESC)
        assertNull(tabs.active)
        assertTrue(tabs.tabs.isEmpty())
    }

    @Test fun clearFiltersPreservesNavigationOrderAndOtherTabs() {
        val tabs=ExplorerTabs<String>()
        tabs.open("a")
        val first=tabs.active!!.id
        tabs.setFilter("first")
        tabs.setType(EntryFilter.IMAGE)
        tabs.open("b")
        val folder=DirectoryEntry("child","Child","vnd.android.document/directory",null,null)
        val trail=requireNotNull(FolderTrail.root().enter(folder,DirectoryResult.Entries(listOf(folder),true)))
        tabs.navigate(trail)
        tabs.setFilter("second")
        tabs.setType(EntryFilter.VIDEO)
        tabs.setOrder(EntryOrder.MODIFIED_ASC)
        val before=tabs.active!!
        tabs.showCategory(StorageKind.DOCUMENT)
        assertEquals("",tabs.active?.filter)
        assertEquals(EntryFilter.DOCUMENT,tabs.active?.type)
        assertSame(trail,tabs.active?.trail)
        assertEquals(EntryOrder.MODIFIED_ASC,tabs.active?.order)
        tabs.clearFilters()
        assertEquals(before.id,tabs.active?.id)
        assertSame(trail,tabs.active?.trail)
        assertEquals(EntryOrder.MODIFIED_ASC,tabs.active?.order)
        assertEquals("",tabs.active?.filter)
        assertEquals(EntryFilter.ALL,tabs.active?.type)
        assertTrue(tabs.switch(first))
        assertEquals("first",tabs.active?.filter)
        assertEquals(EntryFilter.IMAGE,tabs.active?.type)
    }

    @Test fun deniedFiltersClearOnlyExactObservedTabWithoutChangingNavigation() {
        val tabs=ExplorerTabs<String>()
        tabs.open("a")
        tabs.setFilter("private query")
        tabs.setType(EntryFilter.IMAGE)
        tabs.setOrder(EntryOrder.SIZE_DESC)
        val old=tabs.active!!
        tabs.open("b")
        tabs.setFilter("other query")
        tabs.setType(EntryFilter.VIDEO)
        val other=tabs.active!!
        val cleared=requireNotNull(tabs.clearDeniedFilters(old))
        assertEquals("",cleared.filter)
        assertEquals(EntryFilter.ALL,cleared.type)
        assertEquals(old.id,cleared.id)
        assertEquals(old.root,cleared.root)
        assertSame(old.trail,cleared.trail)
        assertEquals(old.order,cleared.order)
        assertSame(other,tabs.active)
        assertNull(tabs.clearDeniedFilters(old))
        assertSame(cleared,tabs.clearDeniedFilters(cleared))
        assertTrue(tabs.switch(cleared.id))
        tabs.setFilter("new query")
        val newer=tabs.active!!
        assertNull(tabs.clearDeniedFilters(cleared))
        assertSame(newer,tabs.active)
        assertEquals("new query",newer.filter)
        tabs.replaceRoot("a")
        assertNull(tabs.clearDeniedFilters(newer))
        assertEquals("",tabs.active?.filter)
    }
}
