package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class FolderTrailTest {
    private fun folder(id: String, name: String = id) =
        DirectoryEntry(id, name, "vnd.android.document/directory", null, null)
    private fun listing(vararg entries: DirectoryEntry) = DirectoryResult.Entries(entries.toList(), true)
    @Test fun rootHasNoParent() {
        val root = FolderTrail.root()
        assertNull(root.currentId)
        assertNull(root.up())
    }
    @Test fun enterObservedFolder() {
        val a = folder("opaque/a", "display")
        val next = requireNotNull(FolderTrail.root().enter(a, listing(a)))
        assertEquals("opaque/a", next.currentId)
        assertEquals("display", next.currentName)
        assertNull(next.parentId)
    }
    @Test fun backRestoresParent() {
        val a = folder("a")
        val b = folder("b")
        val next = requireNotNull(requireNotNull(FolderTrail.root().enter(a, listing(a))).enter(b, listing(b)))
        assertEquals("a", next.parentId)
        assertEquals("a", next.up()?.currentId)
        assertEquals(0, next.up()?.up()?.depth)
    }
    @Test fun unknownEntryCannotBeEntered() {
        assertNull(FolderTrail.root().enter(folder("foreign"), listing(folder("visible"))))
    }
    @Test fun equalButUnobservedObjectCannotReuseSnapshotIdentity() {
        val observed = folder("a")
        assertNull(FolderTrail.root().enter(observed.copy(), listing(observed)))
        assertNotNull(FolderTrail.root().enter(observed, listing(observed)))
    }

    @Test fun changedMetadataCannotReuseSnapshotIdentity() {
        assertNull(FolderTrail.root().enter(folder("a", "changed"), listing(folder("a"))))
    }
    @Test fun filesCannotBeEntered() {
        val file = DirectoryEntry("file", "file", "text/plain", 0, null)
        assertNull(FolderTrail.root().enter(file, listing(file)))
    }
    @Test fun ancestorCycleRejected() {
        val a = folder("a")
        val trail = requireNotNull(FolderTrail.root().enter(a, listing(a)))
        assertNull(trail.enter(a, listing(a)))
    }
    @Test fun depthBoundEnforced() {
        var trail = FolderTrail.root()
        repeat(FolderTrail.MAX_DEPTH) { i ->
            val child = folder(i.toString())
            trail = requireNotNull(trail.enter(child, listing(child)))
        }
        val child = folder("extra")
        assertNull(trail.enter(child, listing(child)))
    }
}
