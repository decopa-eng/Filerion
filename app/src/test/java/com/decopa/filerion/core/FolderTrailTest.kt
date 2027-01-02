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
        assertNull(FolderTrail.root().enter(observed, listing(observed,observed)))
        assertNull(FolderTrail.root().enter(observed, listing(observed.copy(),observed)))
        assertNull(FolderTrail.root().enter(observed, listing(observed,observed.copy(displayName="alias"))))
        val others = List(DirectoryListing.MAX_ENTRIES-1) { folder("other"+it) }
        assertNotNull(FolderTrail.root().enter(observed,DirectoryResult.Entries(others+observed,false)))
        assertNull(FolderTrail.root().enter(observed,DirectoryResult.Entries(others+observed+folder("extra"),false)))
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
    @Test fun listingScopeRequiresRootAndParentContainmentAndLiveGrants() {
        val root = requireNotNull(TreeReadScope.resolve("root",null,null))
        val child = requireNotNull(TreeReadScope.resolve("root","child",null))
        val nested = requireNotNull(TreeReadScope.resolve("root","child","parent"))
        // Local delivery is a permission observation, not provider containment.
        assertTrue(nested.grantsPresent({ true },{ true }))
        assertFalse(nested.grantsPresent({ true },{ it != "parent" }))
        assertFalse(nested.grantsPresent({ true },{ it != "child" }))
        assertFalse(nested.grantsPresent({ false },{ error("Denied root must short circuit") }))
        val grantIds = mutableListOf<String>()
        assertTrue(root.grantsPresent({ true },{ grantIds.add(it); true }))
        assertEquals(listOf("root"),grantIds)
        assertTrue(root.permits({ true },{ it == "root" },{ _,_ -> error("No containment needed") }))
        assertFalse(root.permits({ true },{ false },{ _,_ -> error("No provider call") }))
        val calls = mutableListOf<Pair<String,String>>()
        fun contains(parent: String, target: String): Boolean {
            calls.add(parent to target)
            return true
        }
        assertTrue(child.permits({ true },{ true },::contains))
        assertEquals(listOf("root" to "child"),calls)
        calls.clear()
        assertTrue(nested.permits({ true },{ true },::contains))
        assertEquals(listOf("root" to "parent","root" to "child","parent" to "child"),calls)
        calls.clear()
        assertFalse(nested.permits({ true },{ it != "parent" },::contains))
        assertTrue(calls.isEmpty())
        assertFalse(nested.permits({ true },{ true }) { p,t ->
            calls.add(p to t)
            false
        })
        assertEquals(listOf("root" to "parent"),calls)
        calls.clear()
        var granted = true
        assertFalse(nested.permits({ granted },{ true }) { p,t ->
            calls.add(p to t)
            granted = false
            true
        })
        assertEquals(listOf("root" to "parent"),calls)
        // A file target uses the same opaque containment contract. Revocation
        // after root containment must prevent the subsequent parent query.
        calls.clear()
        val file = requireNotNull(TreeReadScope.resolve("root","file","parent"))
        var parentGranted = true
        assertFalse(file.permits({ true },{ it != "parent" || parentGranted }) { p,t ->
            calls.add(p to t)
            if (t == "file") parentGranted = false
            true
        })
        assertEquals(listOf("root" to "parent","root" to "file"),calls)
        calls.clear()
        parentGranted = true
        assertFalse(file.permits({ true },{ it != "parent" || parentGranted }) { p,t ->
            calls.add(p to t)
            if (p == "parent") parentGranted = false
            true
        })
        assertEquals(listOf("root" to "parent","root" to "file","parent" to "file"),calls)
        for ((target,parent) in listOf(null to "parent","root" to null,"child" to "child",
            " " to null,"child" to " ","x".repeat(4097) to null)) {
            assertNull(TreeReadScope.resolve("root",target,parent))
        }
    }
    @Test fun nestedListingDeliveryAndProviderHintsNeverConferMutationAuthority() {
        val a = folder("parent")
        val b = folder("child")
        val trail = requireNotNull(requireNotNull(FolderTrail.root().enter(a,listing(a)))
            .enter(b,listing(b)))
        val scope = requireNotNull(TreeReadScope.resolve("root",trail.currentId,trail.parentId))
        val loaded = listing(folder("visible")).copy(
            treeIdentity = TreeListingIdentity("provider","root","child","parent"))
        val denied = DirectoryResult.Failure(ListingFailure.DENIED)
        fun deliver(root: Boolean,missing: String?,earlier: DirectoryResult? = null) =
            admitListingDelivery(loaded,scope.grantsPresent({ root },{ it != missing }),earlier)
        assertSame(loaded,deliver(true,null))
        assertEquals(denied,deliver(false,null))
        assertEquals(denied,deliver(true,"parent"))
        assertEquals(denied,deliver(true,"child"))
        assertEquals(denied,deliver(true,null,denied))
        val hint = ProviderFlagHints.Companion::observe
        assertEquals(ProviderFlagHint.UNKNOWN,hint(null,2))
        assertEquals(ProviderFlagHint.UNKNOWN,hint(-1,2))
        assertEquals(ProviderFlagHint.NOT_ADVERTISED,hint(0,2))
        assertEquals(ProviderFlagHint.ADVERTISED_UNQUALIFIED,hint(6,2))
        assertEquals(ProviderFlagHint.NOT_ADVERTISED,hint(4,2))
        // Even explicit provider create/write flags cannot grant an exclusive contract.
        val identity = DestinationIdentity("provider","root","child")
        val preflight = DestinationPreflight.evaluate(identity,"new.txt",1,
            DestinationObservation(identity,true,true,CreationSupport.YES,loaded),null)
        assertEquals(DestinationAdmission.Blocked(DestinationBlock.EXCLUSIVE_UNQUALIFIED),preflight)
        // A caller's claimed destination cannot substitute missing or foreign
        // listing scope even when the provider advertises write/create.
        for (unbound in listOf(loaded.copy(treeIdentity=null),
            loaded.copy(treeIdentity=TreeListingIdentity("other","root","child","parent")))) {
            assertEquals(DestinationAdmission.Blocked(DestinationBlock.IDENTITY_CHANGED),
                DestinationPreflight.evaluate(identity,"new.txt",1,
                    DestinationObservation(identity,true,true,CreationSupport.YES,unbound),null))
        }
    }

    @Test fun observedRowRequiresRootGrantAndRetainedAncestorContainment() {
        val identity = TreeListingIdentity("provider","root","folder","ancestor")
        val scope = requireNotNull(TreeReadScope.observedRow("provider","root","file","folder",identity))
        assertEquals(setOf("root","ancestor","folder","file"),scope.documentIds.toSet())
        assertEquals(4,scope.documentIds.size)
        for (denied in scope.documentIds) {
            assertFalse(scope.grantsPresent({ true },{ it != denied }))
            assertFalse(scope.permits({ true },{ it != denied }) { _,_ -> error("Denied scope queried") })
        }
        val calls = mutableListOf<Pair<String,String>>()
        assertFalse(scope.permits({ true },{ true }) { a,b ->
            calls.add(a to b)
            a != "ancestor" || b != "folder"
        })
        assertEquals(listOf("root" to "ancestor","ancestor" to "folder"),calls)
        calls.clear()
        assertTrue(scope.permits({ true },{ true }) { a,b -> calls.add(a to b); true })
        assertEquals(listOf("root" to "ancestor","ancestor" to "folder","root" to "folder",
            "root" to "file","folder" to "file"),calls)
        assertNull(TreeReadScope.observedRow("provider","root","ancestor","folder",identity))
        assertNull(TreeReadScope.observedRow("other","root","file","folder",identity))
        assertNull(TreeReadScope.observedRow("provider","root","file","folder",null))
        val rootListing = TreeListingIdentity("provider","root","root","root")
        val rootFile = requireNotNull(TreeReadScope.observedRow("provider","root","file",null,rootListing))
        calls.clear()
        assertTrue(rootFile.permits({ true },{ true }) { a,b -> calls.add(a to b); true })
        assertEquals(listOf("root" to "file"),calls)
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
