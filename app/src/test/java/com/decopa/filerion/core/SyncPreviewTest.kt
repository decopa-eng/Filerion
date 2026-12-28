package com.decopa.filerion.core

import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class SyncPreviewTest {
    private val scope = SyncPreview.Scope(UUID(0,1),UUID(0,2))
    private val key = UUID(0,3)
    private val a = StagedCopyEvidence(1,"a".repeat(64))
    private val b = StagedCopyEvidence(1,"b".repeat(64))
    private val c = StagedCopyEvidence(1,"c".repeat(64))
    private val l = SyncPreview.Item(key,"local","1",a)
    private val r = SyncPreview.Item(key,"remote","9",a)
    private fun local(vararg items: SyncPreview.Item, generation: Long = 2, complete: Boolean = true) =
        SyncPreview.Snapshot(scope.local,generation,complete,items.toList())
    private fun remote(vararg items: SyncPreview.Item, generation: Long = 2, complete: Boolean = true) =
        SyncPreview.Snapshot(scope.remote,generation,complete,items.toList())
    private val baseline = SyncPreview.Baseline(scope,local(l,generation=1),remote(r,generation=1))
    private fun decision(left: SyncPreview.Item?, right: SyncPreview.Item?,
                         prior: SyncPreview.Baseline? = baseline,
                         mode: SyncPreview.Mode = SyncPreview.Mode.TWO_WAY): SyncPreview.Decision {
        val result = SyncPreview.compare(scope,mode,local(*listOfNotNull(left).toTypedArray()),
            remote(*listOfNotNull(right).toTypedArray()),prior) as SyncPreview.Result.Plan
        return result.rows.single().decision
    }

    @Test fun threeWayComparisonNeverChoosesAClockWinnerOrInfersDeletion() {
        val editedL = l.copy(version="2",content=b)
        val editedR = r.copy(version="10",content=c)
        assertEquals(SyncPreview.Decision.MATCHED_CONTENT,decision(l,r))
        assertEquals(SyncPreview.Decision.REVIEW_REMOTE_UPDATE,decision(editedL,r))
        assertEquals(SyncPreview.Decision.REVIEW_LOCAL_UPDATE,decision(l,editedR))
        assertEquals(SyncPreview.Decision.REVIEW_CONFLICT,decision(editedL,editedR))
        assertEquals(SyncPreview.Decision.MATCHED_CONTENT,decision(editedL,editedR.copy(content=b)))
        assertEquals(SyncPreview.Decision.REVIEW_CONFLICT,decision(l.copy(content=b),r))
        assertEquals(SyncPreview.Decision.REVIEW_CONFLICT,decision(l.copy(objectId="replacement"),r))
        assertEquals(SyncPreview.Decision.REVIEW_UNKNOWN,decision(l.copy(version=null),r))
        assertEquals(SyncPreview.Decision.REVIEW_UNKNOWN,decision(l,r.copy(content=null)))
        assertEquals(SyncPreview.Decision.REVIEW_MISSING,decision(null,r))
        assertEquals(SyncPreview.Decision.REVIEW_MISSING,decision(editedL,null))
        assertEquals(SyncPreview.Decision.REVIEW_MISSING,decision(null,null))
        assertEquals(SyncPreview.Decision.REVIEW_NEW_REMOTE_COPY,decision(l,null,null))
        assertEquals(SyncPreview.Decision.REVIEW_NEW_LOCAL_COPY,decision(null,r,null))
        assertEquals(SyncPreview.Decision.REVIEW_CONFLICT,decision(editedL,r,null))
        assertEquals(SyncPreview.Decision.REVIEW_DIRECTION,decision(l,editedR,
            mode=SyncPreview.Mode.LOCAL_TO_REMOTE))
        assertEquals(SyncPreview.Decision.REVIEW_DIRECTION,decision(l,null,null,
            SyncPreview.Mode.REMOTE_TO_LOCAL))
    }

    @Test fun scopeCompletenessAndObservationGenerationAreMandatory() {
        fun compare(left: SyncPreview.Snapshot, right: SyncPreview.Snapshot) =
            SyncPreview.compare(scope,SyncPreview.Mode.TWO_WAY,left,right,baseline)
        assertEquals(SyncPreview.Result.Blocked(SyncPreview.Block.WRONG_SCOPE),
            compare(remote(r),remote(r)))
        assertEquals(SyncPreview.Result.Blocked(SyncPreview.Block.INCOMPLETE),
            compare(local(complete=false),remote(r)))
        assertEquals(SyncPreview.Result.Blocked(SyncPreview.Block.STALE),
            compare(local(l.copy(version="changed"),generation=1),remote(r)))
        assertEquals(SyncPreview.Result.Blocked(SyncPreview.Block.REMAPPED),
            compare(local(l.copy(mapping=UUID(0,4))),remote(r)))
        val previous = SyncPreview.Baseline(scope,local(l,generation=3),remote(r,generation=3))
        assertEquals(SyncPreview.Result.Blocked(SyncPreview.Block.STALE),
            SyncPreview.compare(scope,SyncPreview.Mode.TWO_WAY,local(l),remote(r),previous))
        assertTrue(compare(local(l,generation=1),remote(r,generation=1)) is SyncPreview.Result.Plan)
    }

    @Test fun immutableBoundedSnapshotsRejectDuplicateMappingOrObjectAndUnionOverflow() {
        val input=mutableListOf(l)
        val snapshot=SyncPreview.Snapshot(scope.local,2,true,input)
        input.clear()
        val plan=SyncPreview.compare(scope,SyncPreview.Mode.TWO_WAY,snapshot,remote(r))
            as SyncPreview.Result.Plan
        assertSame(l,plan.rows.single().local)
        try {
            (plan.rows as MutableList<SyncPreview.Row>).clear()
            fail("Mutable plan")
        } catch (_: UnsupportedOperationException) { }
        fun denied(block: () -> Unit) {
            try { block(); fail("Invalid snapshot accepted") } catch (_: IllegalArgumentException) { }
        }
        denied { local(l,l.copy(objectId="another")) }
        denied { local(l,l.copy(mapping=UUID(0,4))) }
        denied { SyncPreview.Baseline(scope,local(l),remote(r.copy(content=b))) }
        denied { SyncPreview.Baseline(scope,local(l,complete=false),remote(r)) }
        val many=(1..SyncPreview.MAX_ITEMS).map { i ->
            l.copy(mapping=UUID(1,i.toLong()),objectId="object-$i")
        }
        denied { local(*(many+l).toTypedArray()) }
        assertEquals(SyncPreview.Result.Blocked(SyncPreview.Block.LIMIT),
            SyncPreview.compare(scope,SyncPreview.Mode.TWO_WAY,
                local(*many.toTypedArray()),remote(r)))
    }
}
