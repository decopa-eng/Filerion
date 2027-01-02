package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class ExportSourceScopeTest {
    @Test fun publicationRetainsListingNamespaceAndAllOriginalSourceScopes() {
        val a = DirectoryEntry("a","a.txt","text/plain",1,null)
        val b = DirectoryEntry("b","b.txt","text/plain",2,null)
        val identity = TreeListingIdentity("provider","root","folder","ancestor")
        val listing = DirectoryResult.Entries(listOf(a,b),false,identity)
        val scope = ExportSourceScope.capture("tree","folder",listOf(a,b),listing)
        val observed = requireNotNull(scope.observedScopes("provider","root"))
        assertEquals(2,observed.size)
        assertEquals(identity,scope.treeIdentity)
        assertEquals(setOf("root","folder","ancestor","a"),observed[0].documentIds.toSet())
        assertEquals(setOf("root","folder","ancestor","b"),observed[1].documentIds.toSet())
        assertNull(scope.observedScopes("other","root"))
        assertNull(scope.observedScopes("provider","other-root"))
        assertNull(ExportSourceScope.capture("tree","folder",listOf(a),
            listing.copy(treeIdentity=null)).observedScopes("provider","root"))
        assertNull(ExportSourceScope.capture("tree","elsewhere",listOf(a),
            listing).observedScopes("provider","root"))
        assertTrue(observed.all { it.permits({ true },{ true },{ _,_ -> true }) })
        assertFalse(observed.all { it.grantsPresent({ true },{ id -> id != "ancestor" }) })
        assertFalse(observed.all { it.grantsPresent({ true },{ id -> id != "b" }) })
        assertFalse(observed.all { it.permits({ true },{ true }) { p,c ->
            p != "ancestor" || c != "folder"
        } })
    }

    @Test fun rechecksEveryOriginalSourceAfterPickerAndRejectsUnobservedRows() {
        val a = DirectoryEntry("a","a.txt","text/plain",1,null)
        val b = DirectoryEntry("b","b.txt","text/plain",2,null)
        val listing = DirectoryResult.Entries(listOf(a,b),true)
        val rows = mutableListOf(a,b)
        val scope = ExportSourceScope.capture("root","parent",rows,listing)
        rows.clear()
        assertEquals(2,scope.size)
        assertNull(scope.singleId)
        val visited = mutableListOf<DirectoryEntry>()
        var denied: String? = null
        fun granted(root: String,parent: String?,row: DirectoryEntry): Boolean {
            assertEquals("root",root)
            assertEquals("parent",parent)
            visited.add(row)
            return row.documentId != denied
        }
        assertTrue(scope.allGranted(::granted))
        assertSame(a,visited[0])
        assertSame(b,visited[1])
        denied = "b"
        assertFalse(scope.allGranted(::granted))
        assertTrue(ExportSourceScope.capture("root",null,listOf(a),listing).containsOnly("a"))
        for (invalid in listOf(emptyList(),listOf(a.copy()),listOf(a,a))) {
            try {
                ExportSourceScope.capture("root",null,invalid,listing)
                fail("Invalid scope accepted")
            } catch (_: IllegalArgumentException) { }
        }
    }
}
