package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class BatchRenamePolicyTest {
    private fun file(id: String, name: String, mime: String? = "text/plain") =
        DirectoryEntry(id,name,mime,1,null)
    private fun listing(vararg rows: DirectoryEntry, complete: Boolean = true) =
        DirectoryResult.Entries(rows.toList(),complete)

    @Test fun deterministicLiteralMappingPreservesOriginalAndIgnoresSelectionOrder() {
        val a=file("a","old.a.1.txt")
        val b=file("b","old.old.txt")
        val l=listing(b,a)
        val first=requireNotNull(BatchRenamePolicy.plan(l,listOf(b,a),"old","new"))
        assertEquals(first,BatchRenamePolicy.plan(l,listOf(a,b),"old","new"))
        assertEquals(listOf("new.a.1.txt","new.new.txt"),first.map { it.proposed })
        assertSame(a,first[0].source)
        assertTrue(first.all { it.status==BatchRenameStatus.AVAILABLE_IN_SNAPSHOT })
        assertEquals("old.a.1.txt",a.displayName)
        val literal=file("x","a.[1].txt")
        assertEquals("a.X.txt",BatchRenamePolicy.plan(listing(literal),listOf(literal),"[1]","X")!!.single().proposed)
    }

    @Test fun collisionsWithExistingNamesAndOtherProposalsNeverAdmit() {
        val a=file("a","x_a.txt")
        val b=file("b","a_x.txt")
        val c=file("c","X_a.txt")
        val target=file("d","Ａ.txt. ")
        val l=listing(a,b,c,target)
        val conflict=BatchRenamePolicy.plan(l,listOf(a),"x_","")!!.single()
        assertEquals(BatchRenameStatus.EXISTING_CONFLICT,conflict.status)
        val p=file("p","aX.txt")
        val q=file("q","Xa.txt")
        val pair=listing(p,q)
        val plan=BatchRenamePolicy.plan(pair,listOf(p,q),"X","")!!
        assertTrue(plan.all { it.status==BatchRenameStatus.BATCH_CONFLICT })
        val same=BatchRenamePolicy.plan(listing(c),listOf(c),"X","x")!!.single()
        assertEquals(BatchRenameStatus.SAME_KEY,same.status)
    }

    @Test fun partialAndUnsupportedRowsAndInvalidPortableNamesAreExplicit() {
        val a=file("a","old.txt")
        val b=file("b","untouched")
        val folder=file("f","old","vnd.android.document/directory")
        val unknown=file("u","old",null)
        val l=listing(a,b,folder,unknown,complete=false)
        val p=BatchRenamePolicy.plan(l,l.entries,"old","new")!!
        assertEquals(listOf(BatchRenameStatus.INCOMPLETE,BatchRenameStatus.UNCHANGED,
            BatchRenameStatus.UNSUPPORTED_SOURCE,BatchRenameStatus.UNSUPPORTED_SOURCE),p.map { it.status })
        for (replacement in listOf("CON","a/b","a".repeat(128))) {
            val raw=file("x",if (replacement.length==128) "oldold.txt" else "old.txt")
            val plan=BatchRenamePolicy.plan(listing(raw),listOf(raw),"old",replacement)!!.single()
            assertEquals(BatchRenameStatus.INVALID_NAME,plan.status)
        }
    }

    @Test fun invalidScopeAndExpansionBoundsRejectWithoutMutation() {
        val a=file("a","x".repeat(4096))
        val l=listing(a)
        assertNull(BatchRenamePolicy.plan(l,listOf(a.copy()),"x","z"))
        assertNull(BatchRenamePolicy.plan(l,listOf(a,a),"x","z"))
        assertNull(BatchRenamePolicy.plan(listing(a,a.copy()),listOf(a),"x","z"))
        assertNull(BatchRenamePolicy.plan(l,listOf(a),"","z"))
        assertNull(BatchRenamePolicy.plan(l,listOf(a),"x","z".repeat(129)))
        val result=BatchRenamePolicy.plan(l,listOf(a),"x","z".repeat(128))!!.single()
        assertNull(result.proposed)
        assertEquals(BatchRenameStatus.INVALID_NAME,result.status)
        assertEquals(4096,a.displayName.length)
    }
}
