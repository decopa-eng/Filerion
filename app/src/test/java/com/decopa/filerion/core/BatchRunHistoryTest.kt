package com.decopa.filerion.core

import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class BatchRunHistoryTest {
    @Test fun persistedRunReconcilesOnlyObservedItemCheckpointsWithoutReplay() {
        val root = Files.createTempDirectory("batch-history")
        try {
            val path = root.resolve("history")
            val store = BatchRunHistory(path)
            val stager = PrivateCopyStager(root.resolve("copies"))
            val run = UUID.randomUUID()
            val ids = List(3) { UUID.randomUUID() }
            val running = store.begin(run,ids)
            stager.stage(ids[0],{ byteArrayOf(1).inputStream() },1,1)
            val paused = store.transition(running,BatchRunHistory.Phase.PAUSED)
            val reopened = BatchRunHistory(path)
            val view = reopened.inspect({ false },stager::checkpoint)
            assertTrue(view.complete)
            assertEquals(BatchRunHistory.Phase.PAUSED,view.rows.single().phase)
            assertEquals(listOf(CopyPhase.VERIFIED,null,null),view.rows.single().items.map { it.phase })
            val continued = store.transition(paused,BatchRunHistory.Phase.RUNNING)
            val pausedAgain = store.transition(continued,BatchRunHistory.Phase.PAUSED)
            assertNotEquals(paused,pausedAgain)
            try { store.transition(paused,BatchRunHistory.Phase.RUNNING); fail("Earlier pause replay") }
            catch (_: IOException) {}
            val resumedAgain = store.transition(pausedAgain,BatchRunHistory.Phase.RUNNING)
            store.transition(resumedAgain,BatchRunHistory.Phase.CANCELLED)
            assertEquals(BatchRunHistory.Phase.CANCELLED,reopened.inspect({ false },stager::checkpoint).rows.single().phase)
            try { store.transition(paused,BatchRunHistory.Phase.RUNNING); fail("Stale record") }
            catch (_: IOException) {}
            try { store.begin(run,ids); fail("Duplicate run") } catch (_: IOException) {}
            assertNull(stager.checkpoint(ids[1]))
            assertNull(stager.checkpoint(ids[2]))
        } finally { root.toFile().deleteRecursively() }
    }

    @Test fun corruptOrMissingRunHistoryDoesNotAuthorizeOrRewriteAnything() {
        val root = Files.createTempDirectory("batch-history")
        try {
            val path = root.resolve("history")
            val store = BatchRunHistory(path)
            assertTrue(store.inspect({ false }) { error("Unexpected lookup") }.rows.isEmpty())
            assertFalse(Files.exists(path))
            val id = UUID.randomUUID()
            val running = store.begin(id,listOf(UUID.randomUUID()))
            val file = path.resolve("$id.batch")
            val original = Files.readAllBytes(file)
            val corrupt = original.copyOf().apply { this[lastIndex] = 0 }
            Files.write(file,corrupt)
            val row = store.inspect({ false }) { error("Corrupt record cannot map item") }.rows.single()
            assertNull(row.phase)
            assertTrue(row.items.isEmpty())
            try { store.transition(running,BatchRunHistory.Phase.PAUSED); fail("Corruption accepted") }
            catch (_: IOException) {}
            assertArrayEquals(corrupt,Files.readAllBytes(file))
            try { store.inspect({ true }) { error("Cancelled lookup") }; fail("Cancelled inspection") }
            catch (_: StagedCopy.Cancelled) {}
            Files.write(path.resolve("unknown"),byteArrayOf(1))
            assertFalse(store.inspect({ false }) { null }.complete)
            try { store.begin(UUID.randomUUID(),listOf(UUID.randomUUID())); fail("Unknown entry admitted") }
            catch (_: IOException) {}
            assertArrayEquals(corrupt,Files.readAllBytes(file))
        } finally { root.toFile().deleteRecursively() }
    }
}
