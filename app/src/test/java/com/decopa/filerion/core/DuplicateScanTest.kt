package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class DuplicateScanTest {
    private fun row(id: String, size: Long? = 3, mime: String? = "text/plain") =
        DirectoryEntry(id,id,mime,size,null)
    private fun listing(vararg rows: DirectoryEntry, complete: Boolean = true) =
        DirectoryResult.Entries(rows.toList(),complete)
    private fun hash(data: ByteArray, row: DirectoryEntry, buffer: ByteArray) =
        StagedCopy.hashExact({ ByteArrayInputStream(data) }, requireNotNull(row.sizeBytes), buffer) { false }
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }
    @Test fun sameSizeSameBytesMatchButDifferentBytesDoNot() {
        val a = row("a"); val b = row("b"); val c = row("c")
        val p = DuplicateScan.scan(listing(a,b,c)) { e, buffer ->
            hash(if (e === c) byteArrayOf(3,2,1) else byteArrayOf(1,2,3),e,buffer)
        }
        assertEquals(listOf(a,b),p.groups.single().entries)
        assertSame(a,p.groups.single().entries.first())
        assertEquals(3,p.hashed)
        assertEquals(12L,p.reservedBytes)
        assertEquals(DuplicateLogicalSummary(2,6L,3L),p.logicalSummary())
        // Different sizes and different hashes remain separate groups. Count
        // only successfully matched rows, including zero-byte matches.
        var shared: ByteArray? = null
        val mixed = DuplicateScan.scan(listing(row("a",1),row("b",1),row("c",1),
            row("d",2),row("e",2),row("f",2),row("g",2),
            row("empty1",0),row("empty2",0),
            *Array(4) { row("oversize$it",DuplicateScan.MAX_FILE_BYTES) })) { e, buffer ->
            if (shared == null) shared = buffer else assertSame(shared,buffer)
            assertEquals(3,buffer.size)
            val value = if (e.documentId == "c" || e.documentId == "f" || e.documentId == "g") 2 else 1
            hash(ByteArray(requireNotNull(e.sizeBytes).toInt()) { value.toByte() },e,buffer)
        }
        assertEquals(4,mixed.budgetSkipped)
        assertTrue(requireNotNull(shared).all { it == 0.toByte() })
        assertEquals(4,mixed.groups.size)
        assertEquals(DuplicateLogicalSummary(8,10L,5L),mixed.logicalSummary())
    }
    @Test fun uniqueSizeAndExcludedRowsAreNeverOpened() {
        val p = DuplicateScan.scan(listing(row("a",1),row("b",2),row("unknown",null),
            row("folder",0,"vnd.android.document/directory"),row("large",Long.MAX_VALUE),
            row("noMime",1,null))) { _,_ -> error("Must not open") }
        assertEquals(2,p.uniqueSize)
        assertEquals(4,p.excluded)
        assertEquals(0L,p.reservedBytes)
        assertEquals(DuplicateLogicalSummary(0,0L,0L),p.logicalSummary())
    }
    @Test fun partialListingAndEmptyFiles() {
        val a = row("a",0); val b = row("b",0)
        val p = DuplicateScan.scan(listing(a,b,complete=false)) { e, buffer -> hash(byteArrayOf(),e,buffer) }
        assertFalse(p.listingComplete)
        assertEquals(0L,p.groups.single().bytes)
        assertEquals(2L,p.reservedBytes)
        assertEquals(DuplicateLogicalSummary(2,0L,0L),p.logicalSummary())
    }
    @Test fun duplicateIdentityAndOversizedListingFailBeforeRead() {
        val a = row("a")
        reject { DuplicateScan.scan(listing(a,a.copy())) { _,_ -> error("Must not open") } }
        reject { DuplicateScan.scan(DirectoryResult.Entries(List(513) { row("id$it") },true)) { _,_ -> error("Must not open") } }
    }
    @Test fun failuresCannotBecomeMatchesAndStillConsumeBudget() {
        val p = DuplicateScan.scan(listing(row("a"),row("b"),row("c"),row("d"))) { e, buffer ->
            when(e.documentId) {
                "a" -> throw IOException("unreadable")
                "b" -> throw IOException("unreadable")
                else -> hash(byteArrayOf(1,2,3),e,buffer)
            }
        }
        assertEquals(2,p.failed)
        assertEquals(2,p.hashed)
        assertEquals(16L,p.reservedBytes)
        assertEquals(listOf("c","d"),p.groups.single().entries.map { it.documentId })
        assertEquals(DuplicateLogicalSummary(2,6L,3L),p.logicalSummary())
    }
    @Test fun wholeSizeGroupSkippedWhenOverBudget() {
        val p = DuplicateScan.scan(DirectoryResult.Entries(List(4) { row("id$it",DuplicateScan.MAX_FILE_BYTES) },true)) { _,_ -> error("Must not open") }
        assertEquals(4,p.budgetSkipped)
        assertEquals(0L,p.reservedBytes)
        assertTrue(p.groups.isEmpty())
        assertEquals(DuplicateLogicalSummary(0,0L,0L),p.logicalSummary())
    }
    @Test fun smallerGroupsFirstAndBudgetDoesNotResetAfterFailure() {
        val rows = listOf(row("large1",DuplicateScan.MAX_FILE_BYTES),row("large2",DuplicateScan.MAX_FILE_BYTES),
            row("small1",1),row("small2",1))
        val calls = ArrayList<String>()
        val p = DuplicateScan.scan(DirectoryResult.Entries(rows,true)) { e,buffer ->
            assertEquals(64 * 1024,buffer.size)
            calls.add(e.documentId); throw IOException("failed")
        }
        assertEquals(listOf("small1","small2","large1","large2"),calls)
        assertEquals(4,p.failed)
        assertEquals(2*DuplicateScan.MAX_FILE_BYTES+6,p.reservedBytes)
    }
    @Test fun failedReadsStillPreventLaterGroupFromExceedingBudget() {
        val rows = List(2) { row("small$it",24L*1024*1024) } +
            List(3) { row("large$it",DuplicateScan.MAX_FILE_BYTES) }
        val calls = ArrayList<String>()
        val p = DuplicateScan.scan(DirectoryResult.Entries(rows,true)) { e,_ ->
            calls.add(e.documentId)
            throw IOException("unavailable")
        }
        assertEquals(listOf("small0","small1"),calls)
        assertEquals(2,p.failed)
        assertEquals(3,p.budgetSkipped)
        assertEquals(48L*1024*1024+2,p.reservedBytes)
        assertTrue(p.groups.isEmpty())
    }
    @Test fun deniedScopeAbortsScanAndClearsBufferWithoutLaterReads() {
        val rows = listOf(row("a",1),row("b",1),row("c",2),row("d",2),row("e",2))
        val calls = ArrayList<String>()
        var captured: ByteArray? = null
        try {
            DuplicateScan.scan(DirectoryResult.Entries(rows,true)) { entry, buffer ->
                calls.add(entry.documentId)
                captured = buffer
                if (entry.documentId == "c") throw SecurityException("Scope denied")
                hash(byteArrayOf(7),entry,buffer)
            }
            fail("Denied scope must not return earlier matches")
        } catch (_: SecurityException) { }
        assertEquals(listOf("a","b","c"),calls)
        assertEquals(3,requireNotNull(captured).size)
        assertTrue(requireNotNull(captured).all { it == 0.toByte() })
    }

    @Test fun cancellationDiscardsPartialReport() {
        var cancelled = false
        reject { DuplicateScan.scan(listing(row("a"),row("b")), { cancelled }) { e, buffer ->
            hash(byteArrayOf(1,2,3),e,buffer).also { cancelled = true }
        } }
        reject { DuplicateScan.scan(listing(row("a"),row("b"))) { _,_ -> throw StagedCopy.Cancelled() } }
    }
    @Test fun exactHashRejectsShortLongAndInvalidProgress() {
        val buffer = ByteArray(2)
        for (size in listOf(2L,4L)) reject {
            StagedCopy.hashExact({ ByteArrayInputStream(byteArrayOf(1,2,3)) },size,buffer) { false }
        }
        reject { StagedCopy.hashExact({
            object : java.io.InputStream() {
                override fun read() = 0
                override fun read(b: ByteArray, off: Int, len: Int) = 0
            }
        },3,buffer) { false } }
    }
    @Test fun exactHashMatchesKnownShaAndClosesStream() {
        var closed = false
        val evidence = StagedCopy.hashExact({
            object : ByteArrayInputStream("abc".toByteArray()) {
                override fun close() { closed = true; super.close() }
            }
        },3,ByteArray(2)) { false }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",evidence.sha256)
        assertTrue(closed)
    }
    @Test fun mismatchedReaderEvidenceNeverAdmitted() {
        val p = DuplicateScan.scan(listing(row("a"),row("b"))) { _,_ -> StagedCopyEvidence(2,"0".repeat(64)) }
        assertEquals(2,p.failed)
        assertTrue(p.groups.isEmpty())
    }
    @Test fun all512RowsReuseOneBufferAndAccountExactly() {
        val rows = List(512) { row("id$it",0) }
        var first: ByteArray? = null
        val p = DuplicateScan.scan(DirectoryResult.Entries(rows,true)) { e, buffer ->
            if(first == null) first = buffer else assertSame(first,buffer)
            assertEquals(1,buffer.size)
            hash(byteArrayOf(),e,buffer)
        }
        assertEquals(512,p.hashed)
        assertEquals(512,p.groups.single().entries.size)
        assertEquals(512L,p.reservedBytes)
        assertEquals(p.loaded,p.excluded+p.uniqueSize+p.budgetSkipped+p.failed+p.hashed)
    }
}
