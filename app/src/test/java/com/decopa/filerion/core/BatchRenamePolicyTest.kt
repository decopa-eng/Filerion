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

        // Exact-name dependency analysis is conservative and never changes
        // a blocked proposal into an executable mutation.
        val one = file("1","one.txt")
        val two = file("2","two.txt")
        val three = file("3","three.txt")
        val unrelated = file("4","unrelated")
        val bound = listing(one,two,three,unrelated).copy(
            treeIdentity=TreeListingIdentity("provider","root","root","root"))
        val swap = listOf(BatchRenameRow(one,two.displayName,BatchRenameStatus.EXISTING_CONFLICT),
            BatchRenameRow(two,one.displayName,BatchRenameStatus.EXISTING_CONFLICT),
            BatchRenameRow(three,one.displayName,BatchRenameStatus.EXISTING_CONFLICT))
        val review = requireNotNull(BatchRenameReview.capture(bound,swap))
        assertEquals(BatchRenameReview.Dependency.CYCLE,review.dependency(swap[0]))
        assertEquals(BatchRenameReview.Dependency.CYCLE,review.dependency(swap[1]))
        assertEquals(BatchRenameReview.Dependency.OCCUPIED_BY_SELECTED,review.dependency(swap[2]))
        assertTrue(review.rows.all { it.status == BatchRenameStatus.EXISTING_CONFLICT })
        assertTrue(review.matches(bound.copy(entries=bound.entries.reversed().map { it.copy() })))
        assertFalse(review.matches(bound.copy(complete=false)))
        assertFalse(review.matches(bound.copy(treeIdentity=null)))
        assertFalse(review.matches(bound.copy(entries=bound.entries+file("new","another"))))
        assertFalse(review.matches(bound.copy(entries=bound.entries.map {
            if (it === unrelated) it.copy(displayName="changed") else it
        })))
        assertFalse(review.matches(bound.copy(entries=bound.entries.map {
            if (it === one) it.copy(sizeBytes=2) else it
        })))
        assertNull(BatchRenameReview.capture(bound.copy(complete=false),swap))
        assertNull(BatchRenameReview.capture(bound,swap.map { it.copy(source=it.source.copy()) }))
        val ambiguous = bound.copy(entries=bound.entries+file("alias","TWO.TXT"))
        val uncertain = requireNotNull(BatchRenameReview.capture(ambiguous,swap))
        assertEquals(BatchRenameReview.Dependency.AMBIGUOUS_NAME,uncertain.dependency(swap[0]))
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

    @Test fun numberingAndExtensionModesPreserveDeterministicScopeAndCollisions() {
        val a = file("a","résumé.tar.gz")
        val b = file("b",".profile")
        val c = file("c","photo.JPG")
        val d = file("d","folder","vnd.android.document/directory")
        val e = file("e","plain")
        val occupied = file("other","résumé.tar.zip")
        val l = listing(e,d,c,b,a,occupied)
        val selected = listOf(e,c,d,b,a)
        val numbered = BatchRenamePolicy.plan(l,selected,"P-","",BatchRenamePolicy.Mode.NUMBER)!!
        assertEquals(listOf("P-001_résumé.tar.gz","P-002_.profile","P-003_photo.JPG",null,
            "P-005_plain"),numbered.map { it.proposed })
        assertEquals(numbered,BatchRenamePolicy.plan(l,selected.reversed(),"P-","",BatchRenamePolicy.Mode.NUMBER))
        val changed = BatchRenamePolicy.plan(l,selected,"","zip",BatchRenamePolicy.Mode.EXTENSION)!!
        assertEquals(listOf("résumé.tar.zip",".profile.zip","photo.zip",null,"plain.zip"),
            changed.map { it.proposed })
        assertEquals(BatchRenameStatus.EXISTING_CONFLICT,changed.first().status)
        assertEquals(BatchRenameStatus.UNSUPPORTED_SOURCE,changed[3].status)
        val removed = BatchRenamePolicy.plan(l,selected,"","",BatchRenamePolicy.Mode.EXTENSION)!!
        assertEquals(listOf("résumé.tar",".profile","photo",null,"plain"),removed.map { it.proposed })
        assertEquals(BatchRenameStatus.UNCHANGED,removed[1].status)
        assertEquals(BatchRenameStatus.SAME_KEY,
            BatchRenamePolicy.plan(l,listOf(c),"","jpg",BatchRenamePolicy.Mode.EXTENSION)!!.single().status)
        for (bad in listOf(".zip","a/b","zip ", "é"))
            assertNull(BatchRenamePolicy.plan(l,selected,"",bad,BatchRenamePolicy.Mode.EXTENSION))
        assertNull(BatchRenamePolicy.plan(l,selected,"x","zip",BatchRenamePolicy.Mode.EXTENSION))
        assertNull(BatchRenamePolicy.plan(l,selected,"","x",BatchRenamePolicy.Mode.NUMBER))
        val p = file("p","same.txt")
        val q = file("q","same.log")
        assertTrue(BatchRenamePolicy.plan(listing(p,q),listOf(p,q),"","zip",
            BatchRenamePolicy.Mode.EXTENSION)!!.all { it.status == BatchRenameStatus.BATCH_CONFLICT })
        assertEquals(BatchRenameStatus.INCOMPLETE,
            BatchRenamePolicy.plan(listing(a,complete=false),listOf(a),"","",BatchRenamePolicy.Mode.NUMBER)!!.single().status)
        val long = file("long","x".repeat(255))
        assertEquals(BatchRenameStatus.INVALID_NAME,
            BatchRenamePolicy.plan(listing(long),listOf(long),"","",BatchRenamePolicy.Mode.NUMBER)!!.single().status)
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
