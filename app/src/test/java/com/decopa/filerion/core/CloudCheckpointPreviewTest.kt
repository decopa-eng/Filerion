package com.decopa.filerion.core

import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CloudCheckpointPreviewTest {
    @get:Rule val temp = TemporaryFolder()
    private fun id(n: Long) = UUID(0,n)
    private val binding = CloudReadContract.Binding(id(1),CloudReadContract.Provider.DROPBOX,
        id(2),id(3),CloudReadContract.Extent.COLLECTION)
    private val bytes = StagedCopyEvidence(7,"a".repeat(64))
    private val mapping = mapOf(id(10) to id(110),id(11) to id(111),id(12) to id(112))
    private fun present(n: Long,version: Long = 100) =
        SyncCheckpointStore.Observation(id(n),id(version),SyncCheckpointStore.Presence.PRESENT)
    private fun row(n: Long,version: Long = 100): CloudReadContract.Row {
        val identity = CloudReadContract.Identity(binding,id(n),id(version),
            CloudReadContract.Representation.ORIGINAL_BYTES)
        return CloudReadContract.Row(CloudReadContract.Observation(identity,id(n+100),7,null),
            CloudReadContract.VerifiedRead(identity,bytes))
    }

    @Test fun reopenedCheckpointRetainsRemovedAndUnknownWithoutSuggestingNewCopies() {
        val dir = temp.newFolder().toPath()
        val store = SyncCheckpointStore(dir,binding.scope)
        val first = store.reconcile(null,id(20),id(21),listOf(present(10),present(11),present(12)))
        val reset = store.reset(first.checkpoint,id(22))
        val reconciled = store.reconcile(reset.checkpoint,id(22),id(23),
            listOf(present(10),present(11)))
        val terminal = store.apply(reconciled.checkpoint,id(24),true,listOf(
            SyncCheckpointStore.Observation(id(11),id(101),SyncCheckpointStore.Presence.REPORTED_REMOVED)))
        val current = requireNotNull(SyncCheckpointStore(dir,binding.scope).read())
        val observed = CloudReadContract.snapshotAtCheckpoint(binding,binding,terminal.checkpoint,
            current,mapping,listOf(row(10))) as CloudReadContract.Result.Preview
        assertEquals(terminal.checkpoint.revision,observed.snapshot.generation)
        assertEquals(bytes,observed.snapshot[id(110)]?.content)
        assertEquals(id(100).toString(),observed.snapshot[id(110)]?.version)
        for (key in listOf(id(111),id(112))) {
            assertNotNull(observed.snapshot[key])
            assertNull(observed.snapshot[key]?.content)
            assertNull(observed.snapshot[key]?.version)
        }
        val scope = SyncPreview.Scope(id(90),binding.scope)
        val local = SyncPreview.Snapshot(scope.local,1,true,(10L..12L).map { n ->
            SyncPreview.Item(id(n+100),"local-$n","1",bytes)
        })
        val plan = SyncPreview.compare(scope,SyncPreview.Mode.TWO_WAY,local,observed.snapshot)
            as SyncPreview.Result.Plan
        assertEquals(listOf(SyncPreview.Decision.MATCHED_CONTENT,SyncPreview.Decision.REVIEW_UNKNOWN,
            SyncPreview.Decision.REVIEW_UNKNOWN),plan.rows.map { it.decision })
    }

    @Test fun stalePageIncompleteCoverageAndMismatchedEvidenceFailClosed() {
        val store = SyncCheckpointStore(temp.newFolder().toPath(),binding.scope)
        val start = store.reconcile(null,id(20),id(21),listOf(present(10),present(11),present(12)))
        val partial = store.apply(start.checkpoint,id(22),false,listOf(present(10,101)))
        val complete = store.apply(partial.checkpoint,id(23),true,listOf(
            SyncCheckpointStore.Observation(id(12),id(102),SyncCheckpointStore.Presence.REPORTED_REMOVED)))
        fun preview(state: SyncCheckpointStore.State = complete,
                    expected: SyncCheckpointStore.Checkpoint = state.checkpoint,
                    ids: Map<UUID,UUID> = mapping,
                    rows: List<CloudReadContract.Row> = listOf(row(10,101),row(11)),
                    observed: CloudReadContract.Binding = binding) =
            CloudReadContract.snapshotAtCheckpoint(binding,observed,expected,state,ids,rows)
        fun blocked(reason: CloudReadContract.Block,result: CloudReadContract.Result) =
            assertEquals(CloudReadContract.Result.Blocked(reason),result)
        blocked(CloudReadContract.Block.CHECKPOINT,preview(expected=start.checkpoint))
        blocked(CloudReadContract.Block.INCOMPLETE,preview(state=partial))
        blocked(CloudReadContract.Block.IDENTITY,preview(ids=mapping-id(12)))
        blocked(CloudReadContract.Block.IDENTITY,preview(ids=mapping+(id(99) to id(199))))
        blocked(CloudReadContract.Block.IDENTITY,preview(ids=mapping+(id(12) to id(110))))
        blocked(CloudReadContract.Block.INCOMPLETE,preview(rows=listOf(row(10,101))))
        blocked(CloudReadContract.Block.CHECKPOINT,preview(rows=listOf(row(10),row(11))))
        blocked(CloudReadContract.Block.CHECKPOINT,preview(rows=listOf(row(10,101),row(11),row(12,102))))
        blocked(CloudReadContract.Block.IDENTITY,preview(rows=listOf(row(10,101),row(10,101))))
        blocked(CloudReadContract.Block.SCOPE,preview(observed=binding.copy(account=id(99))))
        assertTrue(preview() is CloudReadContract.Result.Preview)
    }
}
