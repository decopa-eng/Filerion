package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class BatchCopyPolicyTest {
    private fun file(id: String, name: String = id, bytes: Long? = 1) =
        DirectoryEntry(id,name,"text/plain",bytes,null)
    private fun listing(vararg entries: DirectoryEntry, complete: Boolean = true) =
        DirectoryResult.Entries(entries.toList(),complete)
    private fun plan(rows: List<DirectoryEntry>, target: DirectoryResult.Entries = listing(),
                     sameAuthority: Boolean = false): BatchCopyPreview =
        requireNotNull(BatchCopyPolicy.plan(DirectoryResult.Entries(rows,true),rows,target,sameAuthority))
    @Test fun emptySelectionAndForeignObjectRejected() {
        val a = file("a")
        assertNull(BatchCopyPolicy.plan(listing(a),emptyList(),listing(),false))
        assertNull(BatchCopyPolicy.plan(listing(a),listOf(a.copy()),listing(),false))
    }
    @Test fun duplicateIdsAndOversizedListingsRejected() {
        val a = file("a")
        assertNull(BatchCopyPolicy.plan(listing(a,a.copy()),listOf(a),listing(),false))
        assertNull(BatchCopyPolicy.plan(listing(a),listOf(a,a),listing(),false))
        assertNull(BatchCopyPolicy.plan(listing(a),listOf(a),listing(a,a.copy()),false))
        assertNull(BatchCopyPolicy.plan(listing(a),listOf(a),
            DirectoryResult.Entries(List(513) { file("f$it") },true),false))
    }
    @Test fun availableRowsKeepExactObjectsAndByteCount() {
        val a = file("a",bytes=3)
        val b = file("b",bytes=4)
        val p = plan(listOf(a,b))
        assertEquals(7L,p.availableBytes)
        assertTrue(p.withinBudget)
        assertSame(a,p.rows.first().source)
        assertTrue(p.rows.all { it.status == BatchCopyStatus.AVAILABLE_IN_SNAPSHOT })
    }
    @Test fun targetConflictsUseCompatibilityCaseAndTrailingDots() {
        val a = file("a","test.txt")
        for (name in listOf("TEST.TXT","ｔｅｓｔ.txt","test.txt.")) {
            assertEquals(BatchCopyStatus.TARGET_CONFLICT,plan(listOf(a),listing(file("other",name))).rows.single().status)
        }
    }
    @Test fun batchCollisionMarksBothRows() {
        val rows = listOf(file("a","test.txt"),file("b","TEST.TXT"))
        assertTrue(plan(rows).rows.all { it.status == BatchCopyStatus.BATCH_CONFLICT })
    }
    @Test fun sameAuthorityIdentityWinsEvenIfNameChanged() {
        val a = file("a","first")
        val target = listing(file("a","other"))
        assertEquals(BatchCopyStatus.SOURCE_ALIAS,plan(listOf(a),target,true).rows.single().status)
        assertEquals(BatchCopyStatus.AVAILABLE_IN_SNAPSHOT,plan(listOf(a),target,false).rows.single().status)
    }
    @Test fun incompleteTargetNeverAdmitsAvailableRow() {
        val a = file("a")
        assertEquals(BatchCopyStatus.TARGET_INCOMPLETE,plan(listOf(a),listing(complete=false)).rows.single().status)
        assertEquals(BatchCopyStatus.TARGET_CONFLICT,plan(listOf(a),listing(file("b","a"),complete=false)).rows.single().status)
    }
    @Test fun unsupportedAndUnknownSizesSeparate() {
        val folder = DirectoryEntry("dir","dir","vnd.android.document/directory",null,null)
        val p = plan(listOf(folder,file("big",bytes=Long.MAX_VALUE),file("unknown",bytes=null)))
        assertEquals(listOf(BatchCopyStatus.UNSUPPORTED_SOURCE,BatchCopyStatus.UNSUPPORTED_SOURCE,BatchCopyStatus.UNKNOWN_SIZE),p.rows.map { it.status })
        assertEquals(0L,p.availableBytes)
    }
    @Test fun aggregateBudgetBoundary() {
        val rows = List(5) { file("id$it",bytes=ExportPolicy.MAX_BYTES) }
        assertTrue(plan(rows.take(4)).withinBudget)
        assertFalse(plan(rows).withinBudget)
        assertEquals(160L*1024*1024,plan(rows).availableBytes)
    }
    @Test fun fullBoundAndPartialSourceStillCountOnlySelectedRows() {
        val rows = List(512) { file("id$it",bytes=ExportPolicy.MAX_BYTES) }
        val chosen = rows.takeLast(4)
        val source = DirectoryResult.Entries(rows,false)
        val target = DirectoryResult.Entries(List(512) { file("target$it") },true)
        val preview = requireNotNull(BatchCopyPolicy.plan(source,chosen,target,false))
        assertEquals(4,preview.rows.size)
        assertEquals(BatchCopyPolicy.MAX_TOTAL_BYTES,preview.availableBytes)
        assertTrue(preview.withinBudget)
        assertSame(chosen.first(),preview.rows.first().source)
        val all = requireNotNull(BatchCopyPolicy.plan(source,rows,target,false))
        assertEquals(512,all.rows.size)
        assertEquals(512L*ExportPolicy.MAX_BYTES,all.availableBytes)
        assertFalse(all.withinBudget)
    }
    @Test fun selectionMustBeEntirelyVisibleAndObserved() {
        val a = file("a")
        val b = file("b")
        val l = listing(a,b)
        val s = ExplorerSelection()
        s.begin(l)
        s.toggle(a,l)
        s.toggle(b,l)
        assertNull(s.selectedVisible(listOf(a),l))
        assertNull(s.selectedVisible(listOf(a,b.copy()),l))
        assertNull(s.selectedVisible(listOf(a,b),l.copy()))
        assertEquals(listOf(b,a),s.selectedVisible(listOf(b,a),l))
        s.end()
        assertNull(s.selectedVisible(listOf(a,b),l))
    }
}
