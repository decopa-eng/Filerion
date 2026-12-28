package com.decopa.filerion.core

import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SyncCheckpointStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private fun id(n: Long) = UUID(0,n)
    private val scope = id(1)
    private fun present(n: Long, version: Long = 100) =
        SyncCheckpointStore.Observation(id(n),id(version),SyncCheckpointStore.Presence.PRESENT)
    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected checkpoint admission") } catch (_: IOException) { }
    }

    @Test fun cursorAndRowsReopenTogetherAndReplayCannotChangeEither() {
        val dir = temp.newFolder().toPath()
        val store = SyncCheckpointStore(dir,scope)
        val start = store.reconcile(null,id(2),id(3),listOf(present(10),present(11)))
        val page = store.apply(start.checkpoint,id(4),false,listOf(present(10,101)))
        val reopened = SyncCheckpointStore(dir,scope).read()!!
        assertEquals(page.checkpoint,reopened.checkpoint)
        assertEquals(page.rows,reopened.rows)
        assertFalse(reopened.complete)
        denied { store.apply(start.checkpoint,id(5),true,emptyList()) }
        denied { store.apply(page.checkpoint,id(4),true,emptyList()) }
        denied { store.apply(page.checkpoint,id(5),true,listOf(present(12),present(12))) }
        denied { store.apply(page.checkpoint.copy(scope=id(999)),id(5),true,emptyList()) }
        assertEquals(page.checkpoint,store.read()!!.checkpoint)
        val final = store.apply(page.checkpoint,id(5),true,listOf(
            SyncCheckpointStore.Observation(id(10),id(102),SyncCheckpointStore.Presence.REPORTED_REMOVED)))
        assertTrue(final.complete)
        assertEquals(SyncCheckpointStore.Presence.REPORTED_REMOVED,final.rows.first().presence)
        assertEquals(present(11),final.rows.last())
        assertNull(SyncCheckpointStore(dir,id(99)).read())
    }

    @Test fun resetRetainsUncertainIdentitiesAndRejectsPreviousEpoch() {
        val store = SyncCheckpointStore(temp.newFolder().toPath(),scope)
        val start = store.reconcile(null,id(2),id(3),listOf(present(10),present(11)))
        val reset = store.reset(start.checkpoint,id(4))
        assertFalse(reset.complete)
        assertNull(reset.checkpoint.cursor)
        assertTrue(reset.rows.all { it.presence == SyncCheckpointStore.Presence.UNKNOWN })
        denied { store.apply(start.checkpoint,id(5),true,emptyList()) }
        denied { store.apply(reset.checkpoint,id(5),true,emptyList()) }
        denied { store.reconcile(reset.checkpoint,id(2),id(5),emptyList()) }
        val reconciled = store.reconcile(reset.checkpoint,id(4),id(6),listOf(present(10,101)))
        assertTrue(reconciled.complete)
        assertEquals(present(10,101),reconciled.rows.first())
        assertEquals(SyncCheckpointStore.Observation(id(11),null,
            SyncCheckpointStore.Presence.UNKNOWN),reconciled.rows.last())
        denied { store.reconcile(null,id(9),id(9),emptyList()) }
    }

    @Test fun cancelledPublicationPreservesOldRecordAndBlocksBlindRetry() {
        val dir = temp.newFolder().toPath()
        val store = SyncCheckpointStore(dir,scope)
        val start = store.reconcile(null,id(2),id(3),listOf(present(10)))
        val path = dir.resolve("$scope.sync")
        val old = Files.readAllBytes(path)
        // Stop when the exclusively created pending file first becomes visible.
        denied { store.apply(start.checkpoint,id(4),true,listOf(present(10,101))) {
            Files.exists(dir.resolve("$scope.pending"))
        } }
        assertArrayEquals(old,Files.readAllBytes(path))
        assertTrue(Files.exists(dir.resolve("$scope.pending")))
        denied { SyncCheckpointStore(dir,scope).read() }
        denied { store.apply(start.checkpoint,id(4),true,emptyList()) }
    }

    @Test fun corruptOrOversizedStateIsNeverTreatedAsNewEmptyIndex() {
        val dir = temp.newFolder().toPath()
        val store = SyncCheckpointStore(dir,scope)
        val rows = (1..SyncPreview.MAX_ITEMS).map { present(it.toLong()) }
        val start = store.reconcile(null,id(2),id(3),rows)
        denied { store.apply(start.checkpoint,id(4),true,listOf(present(999))) }
        assertEquals(start.checkpoint,store.read()!!.checkpoint)
        val path = dir.resolve("$scope.sync")
        val bytes = Files.readAllBytes(path)
        Files.write(path,bytes.also { it[10] = (it[10].toInt() xor 1).toByte() })
        denied { store.read() }
        denied { store.reconcile(null,id(2),id(3),emptyList()) }
        Files.write(path,ByteArray(20000))
        denied { store.read() }
    }
}
