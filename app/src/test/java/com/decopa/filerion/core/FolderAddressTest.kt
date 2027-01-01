package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class FolderAddressTest {
    private fun folder(id: String,name: String) =
        DirectoryEntry(id,name,"vnd.android.document/directory",null,null)
    private fun listing(vararg rows: DirectoryEntry,complete: Boolean=true) =
        DirectoryResult.Entries(rows.toList(),complete)
    private val root=FolderTrail.root()

    @Test fun exactUnicodeAndPercentNameResolveOnlyObservedOpaqueIdentity() {
        val child=folder("opaque:unrelated/id","%20Türkçe")
        val sibling=folder("another","Türkçe")
        val result=FolderAddress.resolve(root,listing(child,sibling),child.displayName)
        assertTrue(result is FolderAddress.Result.Found)
        val next=(result as FolderAddress.Result.Found).trail
        assertEquals(child.documentId,next.currentId)
        assertEquals(child.displayName,next.currentName)
        assertEquals(0,next.up()?.depth)
        assertEquals(FolderAddress.Result.Rejected.NOT_FOUND,
            FolderAddress.resolve(root,listing(child),"Türkçe"))
        assertEquals(FolderAddress.Result.Rejected.NOT_FOUND,
            FolderAddress.resolve(root,listing(child),"%20TÜRKÇE"))
        assertNull(root.currentId)
    }

    @Test fun nestedPathUsesFreshOpaqueRowsAndDoesNotReturnPartialSuccess() {
        val a = folder("opaque/a","Belgeler")
        val b = folder("opaque:b","%20Arşiv")
        val leaf = listing(DirectoryEntry("file","a.txt","text/plain",1,null))
        val seen = mutableListOf<String?>()
        fun read(trail: FolderTrail): DirectoryResult {
            seen.add(trail.currentId)
            return when (trail.currentId) {
                null -> listing(a.copy())
                a.documentId -> listing(b)
                b.documentId -> leaf
                else -> error("Unexpected identity")
            }
        }
        val result = FolderAddress.resolvePath(root,listing(a),"Belgeler/%20Arşiv",{ false },{ false },::read)
            as FolderAddress.PathResult.Found
        assertEquals(listOf(null,a.documentId,b.documentId),seen)
        assertEquals(b.documentId,result.trail.currentId)
        assertSame(leaf,result.listing)
        val checked = mutableListOf<String?>()
        assertTrue(result.grantsPresent(root) { checked.add(it.currentId); true })
        assertEquals(listOf(null,a.documentId,b.documentId),checked)
        assertFalse(result.grantsPresent(root) { it.currentId != a.documentId })
        val unrelated = (FolderAddress.resolve(root,listing(folder("other","Other")),"Other")
            as FolderAddress.Result.Found).trail
        assertFalse(result.grantsPresent(unrelated) { true })
        assertNull(root.currentId)
        val stale = FolderAddress.resolvePath(root,listing(a),"Belgeler/%20Arşiv",{ false },{ false }) {
            listing(folder("new","Belgeler"))
        }
        assertEquals(FolderAddress.PathResult.Rejected(FolderAddress.Result.Rejected.BLOCKED),stale)
        val incomplete = FolderAddress.resolvePath(root,listing(a),"Belgeler/%20Arşiv",{ false },{ false }) {
            if (it.depth == 0) listing(a) else listing(b,complete=false)
        }
        assertEquals(FolderAddress.PathResult.Rejected(FolderAddress.Result.Rejected.INCOMPLETE),incomplete)
        try {
            FolderAddress.resolvePath(root,listing(a),"Belgeler/%20Arşiv",{ false },{ false }) {
                if (it.depth == 0) listing(a) else if (it.depth == 1) listing(b)
                else DirectoryResult.Failure(ListingFailure.DENIED)
            }
            fail("Denied destination accepted")
        } catch (_: SecurityException) { }
    }

    @Test fun rejectsInvalidRelativeSyntaxAndStopsOnCancellationOrDeadline() {
        for (bad in listOf("/a","a/","a//b","a/../b","a/./b","content://a","a\\b",
            List(9) { "a" }.joinToString("/"),"a".repeat(FolderAddress.MAX_PATH_CHARS+1))) {
            assertNull(FolderAddress.segments(bad))
        }
        assertEquals(listOf("a","%2F"),FolderAddress.segments("a/%2F"))
        assertNotNull(FolderAddress.pathOverflowReplacement(0,Int.MAX_VALUE))
        val a = folder("a","a")
        for (cancel in listOf(true,false)) {
            try {
                FolderAddress.resolvePath(root,listing(a),"a",{ cancel },{ !cancel }) {
                    error("Must not read")
                }
                fail("Stopped address accepted")
            } catch (_: java.io.IOException) { }
        }
    }

    @Test fun rejectsPathsAliasesIncompleteDuplicateIdentityAndNonFolders() {
        val a=folder("a","Folder")
        for (bad in listOf("",".","..","/Folder","x/Folder","content://a","x\\Folder","x／Folder","a".repeat(256)))
            assertEquals(FolderAddress.Result.Rejected.INVALID_NAME,FolderAddress.resolve(root,listing(a),bad))
        for (other in listOf(folder("b","FOLDER"),folder("b","Ｆolder"),folder("b","Folder."),a.copy()))
            assertEquals(FolderAddress.Result.Rejected.AMBIGUOUS,FolderAddress.resolve(root,listing(a,other),"Folder"))
        assertEquals(FolderAddress.Result.Rejected.INCOMPLETE,FolderAddress.resolve(root,listing(a,complete=false),"Folder"))
        assertEquals(FolderAddress.Result.Rejected.NOT_FOUND,FolderAddress.resolve(root,
            listing(a.copy(mimeType="text/plain")),"Folder"))
        val next=(FolderAddress.resolve(root,listing(a),"Folder") as FolderAddress.Result.Found).trail
        assertEquals(FolderAddress.Result.Rejected.BLOCKED,FolderAddress.resolve(next,listing(a),"Folder"))
        val marker=requireNotNull(FolderAddress.overflowReplacement(0,Int.MAX_VALUE))
        assertEquals(FolderAddress.Result.Rejected.INVALID_NAME,FolderAddress.resolve(root,listing(a),marker+"Folder"))
    }
}
