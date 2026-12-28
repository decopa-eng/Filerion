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
