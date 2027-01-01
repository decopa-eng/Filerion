package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class LocalSharePolicyTest {
    @Test fun commonMimeAndExactSelection() {
        val a = DirectoryEntry("a","a.jpg","image/jpeg",null,null)
        val b = DirectoryEntry("b","b.png","image/png",Long.MAX_VALUE,null)
        val c = DirectoryEntry("c","c.txt","text/plain",0,null)
        val d = DirectoryEntry("d","d.jpg","image/jpeg",null,null)
        val listing = DirectoryResult.Entries(listOf(a,b,c,d),false)
        assertEquals("image/jpeg",LocalSharePolicy.mime(listOf(a),listing))
        assertEquals("image/jpeg",LocalSharePolicy.mime(listOf(a,d),listing))
        assertEquals("image/*",LocalSharePolicy.mime(listOf(a,b),listing))
        assertEquals("*/*",LocalSharePolicy.mime(listOf(a,c),listing))
        assertNull(LocalSharePolicy.mime(listOf(a.copy()),listing))
        assertNull(LocalSharePolicy.mime(listOf(a,a),listing))
        assertNull(LocalSharePolicy.mime(listOf(a),listing.copy(entries=listOf(a,a.copy()))))
        assertNull(LocalSharePolicy.mime(emptyList(),listing))
    }
    @Test fun rejectsFoldersUnknownMimeAndExcessSelection() {
        val folder = DirectoryEntry("folder","folder","vnd.android.document/directory",null,null)
        val unknown = DirectoryEntry("unknown","unknown",null,null,null)
        val bad = DirectoryEntry("bad","bad","image/*",1,null)
        val rows = (1..9).map { DirectoryEntry("$it","$it.txt","text/plain",1,null) }
        val listing = DirectoryResult.Entries(rows+listOf(folder,unknown,bad),true)
        for (row in listOf(folder,unknown,bad)) assertNull(LocalSharePolicy.mime(listOf(row),listing))
        assertNull(LocalSharePolicy.mime(rows,listing))
        assertEquals("text/plain",LocalSharePolicy.mime(rows.take(8),listing))
    }
}
