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
        val json = row("json","application/json").copy(displayName="settings.JSON")
        val csv = row("csv","text/csv").copy(displayName="data.csv")
        val html = row("html","text/html").copy(displayName="page.html")
        val md = row("md","text/markdown").copy(displayName="readme.md")
        val xml = row("xml","application/xml").copy(displayName="doc.xml")
        val svg = row("svg","image/svg+xml").copy(displayName="drawing.svg")
        val wrongName = row("wrong-name","application/json").copy(displayName="wrong.bin")
        val wrongMime = row("wrong-mime","application/octet-stream").copy(displayName="wrong.json")
        val directory = row("folder","vnd.android.document/directory").copy(displayName="folder.csv")
        val sources = listOf(json,csv,html,md,xml,svg)
        val snapshot = DirectoryResult.Entries(listOf(a,b,c,d,e)+sources+
            listOf(wrongName,wrongMime,directory),true)
        val report = FolderTextSearch.scan(snapshot,"dünya",{ false },{ false }) { entry ->
            when {
                entry === a -> PlainTextPreview.read({ ByteArrayInputStream("dünya DÜNYA dünya".toByteArray()) })
                entry === b -> PlainTextPreview.read({ ByteArrayInputStream(("dünya"+"x".repeat(8192)).toByteArray()) })
                entry === c -> throw IOException("read failure")
                entry === e -> TextPreview("unmatched",false)
                sources.any { it === entry } -> TextPreview("dünya",false)
                else -> error("unsupported file opened")
            }
        }
        assertEquals(listOf(a,b,c,e)+sources,report.checked)
        assertSame(a,report.hits[0].entry)
        assertEquals(listOf(2,1)+List(sources.size) { 1 },report.hits.map { it.count })
        assertEquals(listOf(false,true)+List(sources.size) { false },report.hits.map { it.prefixOnly })
        assertEquals(4+sources.size,report.eligible)
        assertFalse(FolderTextSearch.eligible(json.copy(),snapshot))
        assertTrue(sources.all { FolderTextSearch.eligible(it,snapshot) })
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
