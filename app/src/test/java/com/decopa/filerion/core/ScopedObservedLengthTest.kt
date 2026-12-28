package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScopedObservedLengthTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun rejects(block: () -> Unit) {
        try { block(); fail("Expected IOException") } catch (_: IOException) { }
    }
    private fun bytes(n: Int) = ByteArrayInputStream(ByteArray(n))
    @Test fun checksumRetainsOriginalEligibilityButUsesNewlyObservedLength() {
        val row = DirectoryEntry("id","sample","text/plain",null,null)
        val snapshot = DirectoryResult.Entries(listOf(row),true)
        assertEquals(3L,FileChecksum.readObserved(row,snapshot,3,{ bytes(3) }).bytes)
        for (n in listOf(2,4)) rejects { FileChecksum.readObserved(row,snapshot,3,{ bytes(n) }) }
        rejects { FileChecksum.readObserved(row,snapshot,FileChecksum.MAX_BYTES+1,{ error("Must not open") }) }
        rejects { FileChecksum.readObserved(row.copy(),snapshot,3,{ error("Must not open") }) }
        assertEquals(2L,FileChecksum.readObserved(row,snapshot,null,{ bytes(2) }).bytes)
    }
    @Test fun stagingBindsNewLengthBeforeVerifiedAndRetainsPostCheck() {
        val stager = PrivateCopyStager(temporary.newFolder().toPath())
        fun stage(id: UUID, length: Long, actual: Int, failAfter: Boolean = false): PrivateStageReceipt =
            stager.stageScopedObservedLength(id,16,null,{ false },{}) { consume ->
                consume({ bytes(actual) },{ false },length)
                if (failAfter) throw IOException("Scope changed")
            }
        val ok = UUID.randomUUID()
        assertEquals(3L,stage(ok,3,3).evidence.bytes)
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(ok)?.progress?.phase)
        for (n in listOf(2,4,3)) {
            val id = UUID.randomUUID()
            rejects { stage(id,3,n,n==3) }
            assertEquals(CopyPhase.FAILED,stager.checkpoint(id)?.progress?.phase)
        }
        val oversized = UUID.randomUUID()
        rejects { stager.stageScopedObservedLength(oversized,16,null,{ false },{}) { consume ->
            consume({ error("Must not open") },{ false },17)
        } }
        assertEquals(CopyPhase.FAILED,stager.checkpoint(oversized)?.progress?.phase)
    }
    @Test fun expectedDigestMustMatchBeforeVerifiedCheckpoint() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val approved = StagedCopyEvidence(3,"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        fun stage(id: UUID, text: String, failAfter: Boolean = false) =
            stager.stageScopedExpectedEvidence(id,3,approved,{ false }) { consume ->
                consume({ ByteArrayInputStream(text.toByteArray()) },{ false })
                if (failAfter) throw IOException("Scope changed")
            }
        val ok = UUID.randomUUID()
        assertEquals(approved,stage(ok,"abc").evidence)
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(ok)?.progress?.phase)
        for ((text,late) in listOf("abd" to false,"abc" to true)) {
            val id = UUID.randomUUID()
            rejects { stage(id,text,late) }
            assertEquals(CopyPhase.FAILED,stager.checkpoint(id)?.progress?.phase)
            assertNull(stager.checkpoint(id)?.evidence)
            assertArrayEquals(text.toByteArray(),java.nio.file.Files.readAllBytes(root.resolve("$id.stage")))
            rejects { stager.revalidate(id) }
        }
        val over = UUID.randomUUID()
        rejects { stager.stageScopedExpectedEvidence(over,2,approved,{ false }) { error("Must not open") } }
        assertNull(stager.checkpoint(over))
    }

    @Test fun gitWholeReadRequiresExactObservedLength() {
        val head = "ref: refs/heads/main\n".toByteArray()
        fun read(size: Long?) = GitHeadPreview.readObserved({ ByteArrayInputStream(head) },size)
        assertEquals("main",read(head.size.toLong()).value)
        assertEquals("main",read(null).value)
        rejects { read(head.size.toLong()-1) }
        rejects { read(head.size.toLong()+1) }
        rejects { GitHeadPreview.readObserved({ error("Must not open") },1025) }
    }
    @Test fun sqliteChecksOnlyHeaderMinimumWithoutReadingWholeFile() {
        rejects { SqliteHeaderPreview.readObserved({ error("Must not open") },99) }
        val header = ByteArray(100)
        "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII).copyInto(header)
        ByteBuffer.wrap(header).putShort(16,4096.toShort())
        header[18]=1; header[19]=1; header[21]=64; header[22]=32; header[23]=32
        val input = ByteArrayInputStream(header+ByteArray(4096))
        assertEquals(4096,SqliteHeaderPreview.readObserved({ input },4196).pageBytes)
        assertEquals(4096,input.available())
    }
}
