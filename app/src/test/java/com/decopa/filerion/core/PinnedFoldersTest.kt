package com.decopa.filerion.core

import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class PinnedFoldersTest {
    private fun folder(id: String,name: String) = DirectoryEntry(id,name,"vnd.android.document/directory",null,null)
    private fun listing(vararg rows: DirectoryEntry,complete: Boolean=true) =
        DirectoryResult.Entries(rows.toList(),complete)
    private fun enter(trail: FolderTrail,row: DirectoryEntry) = requireNotNull(trail.enter(row,listing(row)))

    @Test fun persistentRecordReopensOnlyExactRootAndObservedIdentityChain() {
        val a = folder("opaque:a","First")
        val b = folder("opaque:b","Türkçe")
        val trail = enter(enter(FolderTrail.root(),a),b)
        val pin = requireNotNull(PinnedFolders.capture("root",trail))
        val encoded = requireNotNull(PinnedFolders.empty().with(pin)).encode()
        assertFalse(encoded.contains("opaque:"))
        val saved = requireNotNull(PinnedFolders.decode(encoded))
        assertTrue(saved.forRoot("other").isEmpty())
        val loaded = saved.forRoot("root").single()
        assertEquals(pin,loaded)
        val final = listing()
        val result = PinnedFolders.reobserve("root",loaded,{false},{false}) {
            when (it.currentId) {
                null -> listing(a.copy())
                a.documentId -> listing(b.copy())
                b.documentId -> final
                else -> error("Wrong scope")
            }
        }
        assertTrue(trail.sameIdentityPath(result.trail))
        assertSame(final,result.listing)
        assertFalse(result.grantsPresent { it.currentId != a.documentId })
        assertTrue(saved.without(loaded).forRoot("root").isEmpty())
    }
    @Test fun rejectsReplacedRenamedAmbiguousOrIncompleteFoldersAndInvalidRecords() {
        val a = folder("a","Folder")
        val pin = requireNotNull(PinnedFolders.capture("root",enter(FolderTrail.root(),a)))
        fun reject(root: String="root",rows: DirectoryResult = listing(a),cancel: Boolean=false) {
            try {
                PinnedFolders.reobserve(root,pin,{cancel},{false}) {
                    if (it.depth == 0) rows else listing()
                }
                fail("Unexpected saved folder match")
            } catch (_: IOException) { }
        }
        reject("other")
        reject(rows=listing(folder("new","Folder")))
        reject(rows=listing(folder("a","Renamed")))
        reject(rows=listing(a,a.copy()))
        reject(rows=listing(a,complete=false))
        reject(cancel=true)
        val encoded = requireNotNull(PinnedFolders.empty().with(pin)).encode()
        assertNull(PinnedFolders.decode(encoded+"|"+encoded.substringAfter('|')))
        assertNull(PinnedFolders.decode(encoded+"!"))
        var saved = PinnedFolders.empty()
        for (i in 0 until PinnedFolders.MAX_PINS) {
            saved = requireNotNull(saved.with(requireNotNull(PinnedFolders.capture("root"+i,enter(FolderTrail.root(),a)))))
        }
        assertNotNull(PinnedFolders.decode(saved.encode()))
        assertNull(saved.with(pin))
    }
}
