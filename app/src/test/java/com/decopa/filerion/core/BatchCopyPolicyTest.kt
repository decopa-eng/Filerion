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

        val blocked = file("blocked","occupied")
        val c = file("c",bytes=2)
        val d = file("d",bytes=1)
        val source = listing(a,blocked,b,c,d).copy(
            treeIdentity=TreeListingIdentity("provider","root","root","root"))
        val target = listing(file("target","occupied")).copy(
            treeIdentity=TreeListingIdentity("provider","other","other","other"))
        val selected = listOf(a,blocked,b,c,d)
        assertNull(BatchStagePlan.create(source.copy(complete=false),selected,target))
        assertNull(BatchStagePlan.create(source,selected,target.copy(treeIdentity=null)))
        assertNull(BatchStagePlan.create(source,selected,source))
        val batch = requireNotNull(BatchStagePlan.create(source,selected,target))
        val root = java.nio.file.Files.createTempDirectory("batch-stage-test")
        try {
            val stager = PrivateCopyStager(root)
            val calls = mutableListOf<DirectoryEntry>()
            val outcomes = batch.execute({ false }) { entry,id ->
                calls.add(entry)
                stager.stage(id,{ java.io.ByteArrayInputStream(
                    if (entry === b) byteArrayOf(1) else ByteArray(requireNotNull(entry.sizeBytes).toInt())) },
                    requireNotNull(entry.sizeBytes),entry.sizeBytes)
            }
            assertEquals(listOf(a,b),calls)
            assertEquals(listOf(BatchStagePlan.State.PREPARED,BatchStagePlan.State.SKIPPED,
                BatchStagePlan.State.FAILED,BatchStagePlan.State.NOT_ATTEMPTED,
                BatchStagePlan.State.NOT_ATTEMPTED),outcomes.map { it.state })
            val saved = requireNotNull(outcomes.first().receipt)
            assertEquals(saved,stager.revalidate(saved.operationId))
            assertEquals(CopyPhase.FAILED,stager.checkpoint(requireNotNull(outcomes[2].operationId))?.progress?.phase)
            assertTrue(outcomes.drop(1).all { it.receipt == null })
            try { batch.execute({ false }) { _,_ -> error("replayed") }; fail("Replay accepted") }
            catch (_: java.io.IOException) {}
            val cancelled = requireNotNull(BatchStagePlan.create(source,selected,target))
                .execute({ true }) { _,_ -> error("cancelled source opened") }
            assertEquals(BatchStagePlan.State.CANCELLED,cancelled.first().state)
            assertEquals(BatchStagePlan.State.SKIPPED,cancelled[1].state)
            assertTrue(cancelled.drop(2).all { it.state == BatchStagePlan.State.NOT_ATTEMPTED })
            val hashes = selected.indices.map { i -> i.toString().repeat(64) }.toSet()
            val allReady = requireNotNull(BatchStagePlan.create(source,selected,target))
                .execute({ false }) { entry,id ->
                    stager.stage(id,{ java.io.ByteArrayInputStream(ByteArray(requireNotNull(entry.sizeBytes).toInt())) },
                        requireNotNull(entry.sizeBytes),entry.sizeBytes)
                }
            val saves = BatchSaveSession(requireNotNull(source.treeIdentity),allReady,hashes)
            assertNull(saves.begin(1,source))
            assertNull(saves.begin(0,source.copy(treeIdentity=null)))
            assertNull(saves.begin(0,source.copy(entries=source.entries.map {
                if (it === a) it.copy(sizeBytes=2) else it
            })))
            val fresh = source.copy(entries=source.entries.map { it.copy() })
            val first = requireNotNull(saves.begin(0,fresh))
            assertSame(fresh.entries.first(),first.entry)
            assertEquals(hashes,first.excludedTargets)
            assertNull(saves.begin(2,fresh))
            val used = "a".repeat(64)
            val output = java.io.ByteArrayOutputStream()
            val actual = stager.exportNewDocument(first.receipt,object : NewDocumentTarget {
                override val fingerprint = used
                override fun checkEmpty() { assertEquals(0,output.size()) }
                override fun openOutput(): java.io.OutputStream = output
                override fun openRead() = java.io.ByteArrayInputStream(output.toByteArray())
                override fun checkAfter(expectedBytes: Long) {
                    assertEquals(expectedBytes,output.size().toLong())
                }
            })
            assertTrue(saves.finish(first,actual))
            assertEquals(CopyPhase.COMMITTED,stager.checkpoint(first.receipt.operationId)?.progress?.phase)
            assertNull(saves.begin(0,fresh))
            val second = requireNotNull(saves.begin(2,fresh))
            assertTrue(used in second.excludedTargets)
            assertFalse(saves.finish(first,NewDocumentReceipt(first.receipt.operationId,first.receipt.evidence,used)))
            assertFalse(saves.finish(second,NewDocumentReceipt(second.receipt.operationId,second.receipt.evidence,used)))
            assertEquals(BatchSaveSession.State.UNRESOLVED,saves.rows[2].state)
            assertEquals(BatchSaveSession.State.COMMITTED,saves.rows[0].state)
            assertNull(saves.begin(3,fresh))
            val stopped = BatchSaveSession(requireNotNull(source.treeIdentity),allReady,hashes)
            val picked = requireNotNull(stopped.begin(0,fresh))
            stopped.cancelPicker()
            assertEquals(BatchSaveSession.State.CANCELLED,stopped.rows[0].state)
            assertFalse(stopped.finish(picked,NewDocumentReceipt(picked.receipt.operationId,picked.receipt.evidence,used)))
            assertNull(stopped.begin(2,fresh))
        } finally { root.toFile().deleteRecursively() }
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
    @Test fun batchPauseContinuesOnlyUnstartedItemsAndIsolatesOtherRuns() {
        val a = file("a",bytes=3)
        val b = file("b",bytes=4)
        val source = listing(a,b).copy(treeIdentity=TreeListingIdentity("p","r","r","r"))
        val target = listing().copy(treeIdentity=TreeListingIdentity("p","t","t","t"))
        fun queue() = requireNotNull(BatchStagePlan.create(source,listOf(a,b),target))
        val first = queue()
        val other = queue()
        assertNotEquals(first.runId,other.runId)
        val root = java.nio.file.Files.createTempDirectory("batch-pause")
        try {
            val stager = PrivateCopyStager(root)
            val calls = mutableListOf<Pair<DirectoryEntry,java.util.UUID>>()
            fun stage(entry: DirectoryEntry,id: java.util.UUID): PrivateStageReceipt {
                calls.add(entry to id)
                return stager.stage(id,{ java.io.ByteArrayInputStream(ByteArray(requireNotNull(entry.sizeBytes).toInt())) },
                    requireNotNull(entry.sizeBytes),entry.sizeBytes)
            }
            val paused = first.runSlice(source,false,{ false },{ calls.isNotEmpty() },::stage)
            assertTrue(paused.paused)
            assertEquals(1,paused.outcomes.size)
            assertEquals(BatchStagePlan.State.PREPARED,paused.outcomes.single().state)
            val firstReceipt = requireNotNull(paused.outcomes.single().receipt)
            assertEquals(firstReceipt,stager.revalidate(firstReceipt.operationId))
            val independent = other.execute({ false },::stage)
            assertTrue(independent.all { it.state == BatchStagePlan.State.PREPARED })
            val fresh = source.copy(entries=source.entries.map { it.copy() })
            val resumed = first.runSlice(fresh,true,{ false },{ false },::stage)
            assertFalse(resumed.paused)
            assertEquals(2,resumed.outcomes.size)
            assertSame(fresh.entries[1],calls.last().first)
            assertEquals(firstReceipt,resumed.outcomes.first().receipt)
            assertEquals(4,calls.map { it.second }.toSet().size)
            try { first.runSlice(fresh,true,{ false },{ false },::stage); fail("Replay") }
            catch (_: java.io.IOException) {}
            val stale = queue()
            assertTrue(stale.runSlice(source,false,{ false },{ true },::stage).paused)
            val changed = fresh.copy(entries=listOf(a,b.copy(sizeBytes=5)))
            assertTrue(stale.runSlice(changed,true,{ false },{ false },::stage).outcomes.all {
                it.state == BatchStagePlan.State.NOT_ATTEMPTED
            })
            val cancelled = queue()
            assertTrue(cancelled.runSlice(source,false,{ false },{ true },::stage).paused)
            val stopped = cancelled.runSlice(fresh,true,{ true },{ false },::stage)
            assertEquals(listOf(BatchStagePlan.State.CANCELLED,BatchStagePlan.State.NOT_ATTEMPTED),
                stopped.outcomes.map { it.state })
            val ended = queue()
            assertTrue(ended.runSlice(source,false,{ false },{ true },::stage).paused)
            assertTrue(ended.endPaused().outcomes.all { it.state == BatchStagePlan.State.NOT_ATTEMPTED })
            assertEquals(4,calls.size)
        } finally { root.toFile().deleteRecursively() }
    }

}
