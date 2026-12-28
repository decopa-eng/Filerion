package com.decopa.filerion.core

import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class CleanupReviewTest {
    private fun file(id: String, name: String, bytes: Long?=10, mime: String?="text/plain") =
        DirectoryEntry(id,name,mime,bytes,null)

    @Test fun onlyExplicitExactSelectedRowsReviewedWithConservativeExclusions() {
        val a=file("a","a.txt",Long.MAX_VALUE)
        val b=file("b","b.txt",Long.MAX_VALUE)
        val folder=file("folder","folder",0,"vnd.android.document/directory")
        val unknown=file("unknown","unknown.txt",10,null)
        val noSize=file("size","size.txt",null)
        val unsafe=file("unsafe","../x.txt")
        val alias=file("alias","report.txt")
        val other=file("other","REPORT.TXT")
        val untouched=file("untouched","untouched.txt")
        val selected=listOf(a,b,folder,unknown,noSize,unsafe,alias)
        val snapshot=DirectoryResult.Entries(selected+listOf(other,untouched),true)
        val report=requireNotNull(CleanupReview.plan(snapshot,selected))
        assertEquals(2,report.reviewed)
        assertEquals(5,report.excluded)
        assertEquals(2,report.unselected)
        assertEquals(BigInteger.valueOf(Long.MAX_VALUE).multiply(BigInteger.valueOf(2)),report.declaredBytes)
        assertEquals(listOf(CleanupReview.Status.REVIEW_ONLY,CleanupReview.Status.REVIEW_ONLY,
            CleanupReview.Status.FOLDER,CleanupReview.Status.UNKNOWN_TYPE,CleanupReview.Status.UNKNOWN_SIZE,
            CleanupReview.Status.UNSAFE_NAME,CleanupReview.Status.AMBIGUOUS_NAME),report.rows.map { it.status })
        assertSame(a,report.rows.first().entry)
        assertEquals(selected+listOf(other,untouched),snapshot.entries)
    }

    @Test fun partialAndAmbiguousIdentityNeverBecomeReviewable() {
        val a=file("a","a.txt")
        val snapshot=DirectoryResult.Entries(listOf(a),false)
        val report=requireNotNull(CleanupReview.plan(snapshot,listOf(a)))
        assertFalse(report.complete)
        assertEquals(0,report.reviewed)
        assertEquals(BigInteger.ZERO,report.declaredBytes)
        assertEquals(CleanupReview.Status.INCOMPLETE_LISTING,report.rows.single().status)
        assertNull(CleanupReview.plan(snapshot,listOf(a.copy())))
        assertNull(CleanupReview.plan(snapshot,emptyList()))
        assertNull(CleanupReview.plan(DirectoryResult.Entries(listOf(a,a.copy()),true),listOf(a)))
        val b=file("b","b.txt")
        assertNull(CleanupReview.plan(DirectoryResult.Entries(listOf(a,b),true),listOf(a,a)))
    }
}
