package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InterruptedIOException
import org.junit.Assert.*
import org.junit.Test

class FolderTextSearchTest {
    private fun row(id: String,mime: String = "text/plain") = DirectoryEntry(id,id,mime,null,null)
    private inline fun <reified T: Throwable> rejects(action: () -> Unit) {
        try { action() } catch (e: Throwable) {
            if (e is T) return
            throw e
        }
        fail("Expected exception")
    }

    @Test fun literalCountsExactRowsAndExplicitPartialCoverage() {
        val a = row("a")
        val b = row("b")
        val c = row("c")
        val d = row("d","application/octet-stream")
        val e = row("e")
        val snapshot = DirectoryResult.Entries(listOf(a,b,c,d,e),true)
        val report = FolderTextSearch.scan(snapshot,"dünya",{ false },{ false }) { entry ->
            when {
                entry === a -> PlainTextPreview.read({ ByteArrayInputStream("dünya DÜNYA dünya".toByteArray()) })
                entry === b -> PlainTextPreview.read({ ByteArrayInputStream(("dünya"+"x".repeat(8192)).toByteArray()) })
                entry === c -> throw IOException("read failure")
                entry === e -> TextPreview("unmatched",false)
                else -> error("unsupported file opened")
            }
        }
        assertEquals(listOf(a,b,c,e),report.checked)
        assertSame(a,report.hits[0].entry)
        assertEquals(listOf(2,1),report.hits.map { it.count })
        assertEquals(listOf(false,true),report.hits.map { it.prefixOnly })
        assertEquals(1,report.failed)
        assertEquals(1,report.prefixes)
        assertFalse(report.complete)
        assertTrue(FolderTextSearch.scan(DirectoryResult.Entries(listOf(a,d),true),"x",
            { false },{ false }) { TextPreview("x",false) }.complete)
    }

    @Test fun boundedDeadlineInvalidIdentityAndCancellationDoNotOverread() {
        val rows = (0..32).map { row(it.toString()) }
        val snapshot = DirectoryResult.Entries(rows,true)
        var reads = 0
        val report = FolderTextSearch.scan(snapshot,"x",{ false },{ false }) {
            reads++; TextPreview("x",false)
        }
        assertEquals(32,reads)
        assertEquals(32,report.hits.size)
        assertFalse(report.complete)
        reads = 0
        val timed = FolderTextSearch.scan(snapshot,"x",{ false },{ reads >= 2 }) {
            reads++; TextPreview("x",false)
        }
        assertEquals(2,timed.checked.size)
        assertFalse(timed.complete)
        rejects<IOException> {
            FolderTextSearch.scan(DirectoryResult.Entries(listOf(rows[0],rows[0].copy()),true),
                "x",{ false },{ false }) { error("ambiguous source opened") }
        }
        rejects<IOException> {
            FolderTextSearch.scan(snapshot,"",{ false },{ false }) { error("invalid query opened") }
        }
        rejects<InterruptedIOException> {
            FolderTextSearch.scan(snapshot,"x",{ false },{ false }) { throw InterruptedIOException() }
        }
        rejects<SecurityException> {
            FolderTextSearch.scan(snapshot,"x",{ false },{ false }) { throw SecurityException() }
        }
        assertFalse(FolderTextSearch.scan(DirectoryResult.Entries(emptyList(),false),"x",
            { false },{ false }) { error("empty folder read") }.complete)
    }
}
