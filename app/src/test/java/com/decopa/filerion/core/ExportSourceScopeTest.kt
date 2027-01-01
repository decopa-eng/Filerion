package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class ExportSourceScopeTest {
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
