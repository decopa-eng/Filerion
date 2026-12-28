package com.decopa.filerion.core

import java.io.IOException
import java.io.InterruptedIOException
import org.junit.Assert.*
import org.junit.Test

class FolderShortcutsTest {
    private fun folder(id: String, name: String = id, modified: Long? = 7) =
        DirectoryEntry(id,name,"vnd.android.document/directory",null,modified)
    private fun listing(vararg rows: DirectoryEntry, complete: Boolean = true) =
        DirectoryResult.Entries(rows.toList(),complete)
    private fun enter(parent: FolderTrail, row: DirectoryEntry) = requireNotNull(parent.enter(row,listing(row)))
    private fun rejects(block: () -> Unit) {
        try { block(); fail("Expected IOException") } catch (_: IOException) { }
    }

    @Test fun shortcutsAreTabBoundLimitedAndClearedWithoutRelinking() {
        val store = FolderShortcuts()
        val root = FolderTrail.root()
        val one = enter(root,folder("one"))
        assertEquals(FolderShortcuts.Change.UNSUPPORTED,store.toggle(1,root))
        assertEquals(FolderShortcuts.Change.ADDED,store.toggle(1,one))
        assertTrue(store.items(2).isEmpty())
        val saved = store.items(1).single()
        assertTrue(store.contains(saved))
        val samePath = enter(root,folder("one","renamed"))
        assertEquals(FolderShortcuts.Change.REMOVED,store.toggle(1,samePath))
        assertFalse(store.contains(saved))
        repeat(FolderShortcuts.MAX_SHORTCUTS) { n ->
            assertEquals(FolderShortcuts.Change.ADDED,store.toggle(1,enter(root,folder("id"+n))))
        }
        assertEquals(FolderShortcuts.Change.LIMIT,store.toggle(2,one))
        store.clearTab(1)
        assertTrue(store.items(1).isEmpty())
        assertEquals(FolderShortcuts.Change.ADDED,store.toggle(2,one))
        store.clear()
        assertTrue(store.items(2).isEmpty())
        var deep = root
        repeat(FolderShortcuts.MAX_DEPTH+1) { deep = enter(deep,folder("deep"+it)) }
        assertEquals(FolderShortcuts.Change.UNSUPPORTED,store.toggle(1,deep))
    }

    @Test fun reobservesExactCompleteAncestryAndRejectsStaleDeniedOrCancelledPaths() {
        val store = FolderShortcuts()
        val a = folder("a")
        val b = folder("b")
        val old = enter(enter(FolderTrail.root(),a),b)
        store.toggle(1,old)
        val saved = store.items(1).single()
        fun resolve(block: (FolderTrail) -> DirectoryResult) =
            FolderShortcuts.reobserve(saved,{ false },{ false },block)
        var queried = 0
        val fresh = resolve { p ->
            queried++
            if (p.depth == 0) listing(a.copy()) else listing(b.copy())
        }
        assertEquals(2,queried)
        assertTrue(old.sameIdentityPath(fresh))
        assertNotSame(old,fresh)
        rejects { resolve { listing(folder("replacement","a")) } }
        rejects { resolve { listing(a.copy(displayName="changed")) } }
        rejects { resolve { listing(a.copy(modifiedMillis=8)) } }
        rejects { resolve { listing(a,complete=false) } }
        rejects { resolve { listing(a,a.copy()) } }
        try {
            resolve { p -> if (p.depth==0) listing(a) else DirectoryResult.Failure(ListingFailure.DENIED) }
            fail("Denied scope")
        } catch (_: SecurityException) { }
        var stopped=false
        try {
            FolderShortcuts.reobserve(saved,{ stopped },{ false }) {
                stopped=true
                listing(a)
            }
            fail("Cancelled shortcut")
        } catch (_: InterruptedIOException) { }
        rejects { FolderShortcuts.reobserve(saved,{ false },{ true }) { error("Must not query") } }
    }
}
