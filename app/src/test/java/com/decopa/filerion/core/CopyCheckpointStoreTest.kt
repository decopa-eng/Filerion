package com.decopa.filerion.core

import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CopyCheckpointStoreTest {
    @get:Rule val temporary = TemporaryFolder()
    private val id = UUID.fromString("11111111-2222-3333-4444-555555555555")

    @Test fun reopenPreservesCheckpoint() {
        val root = temporary.newFolder().toPath()
        val store = CopyCheckpointStore(root)
        store.begin(id)
        val saved = store.advance(id, 0, CopyEvent.START)
        assertEquals(CopyPhase.STAGING, saved?.progress?.phase)
        assertEquals(saved, CopyCheckpointStore(root).read(id))
    }

    @Test fun staleRevisionAndDuplicateBeginDenied() {
        val store = CopyCheckpointStore(temporary.newFolder().toPath())
        store.begin(id)
        assertNull(store.begin(id))
        val saved = store.advance(id, 0, CopyEvent.START)
        assertNull(store.advance(id, 0, CopyEvent.VERIFY))
        assertEquals(saved, store.read(id))
    }

    @Test fun invalidPublishDoesNotChangeCheckpoint() {
        val store = CopyCheckpointStore(temporary.newFolder().toPath())
        val saved = store.begin(id)
        assertNull(store.advance(id, 0, CopyEvent.BEGIN_PUBLISH))
        assertEquals(saved, store.read(id))
    }

    @Test fun interruptedPublishPersistsUnresolved() {
        val root = temporary.newFolder().toPath()
        val store = CopyCheckpointStore(root)
        store.begin(id)
        store.advance(id, 0, CopyEvent.START)
        store.advance(id, 1, CopyEvent.VERIFY)
        store.advance(id, 2, CopyEvent.BEGIN_PUBLISH)
        val reopened = CopyCheckpointStore(root)
        val unresolved = reopened.advance(id, 3, CopyEvent.INTERRUPTED)
        assertEquals(CopyPhase.UNRESOLVED, unresolved?.progress?.phase)
        assertNull(reopened.advance(id, 4, CopyEvent.BEGIN_PUBLISH))
        assertEquals(unresolved, reopened.read(id))
    }

    @Test(expected = IOException::class)
    fun malformedRecordRejected() {
        val root = temporary.newFolder().toPath()
        Files.write(root.resolve("$id.checkpoint"), "broken".toByteArray())
        CopyCheckpointStore(root).read(id)
    }

    @Test(expected = IOException::class)
    fun wrongIdentityRejected() {
        val root = temporary.newFolder().toPath()
        Files.write(root.resolve("$id.checkpoint"), "1|${UUID.randomUUID()}|0|PLANNED".toByteArray())
        CopyCheckpointStore(root).read(id)
    }

    @Test(expected = IOException::class)
    fun inconsistentPhaseRejected() {
        val root = temporary.newFolder().toPath()
        Files.write(root.resolve("$id.checkpoint"), "1|$id|0|COMMITTED".toByteArray())
        CopyCheckpointStore(root).read(id)
    }

    @Test(expected = IOException::class)
    fun oversizedRecordRejected() {
        val root = temporary.newFolder().toPath()
        Files.write(root.resolve("$id.checkpoint"), ByteArray(257))
        CopyCheckpointStore(root).read(id)
    }
}
