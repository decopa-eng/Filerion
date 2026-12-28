package com.decopa.filerion.core

import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class StorageAnalysisTest {
    private fun row(id: String, mime: String? = "text/plain", size: Long? = 1,
                    name: String = id) = DirectoryEntry(id,name,mime,size,null)
    private fun analyze(vararg rows: DirectoryEntry, complete: Boolean = true) =
        requireNotNull(StorageAnalysis.analyze(DirectoryResult.Entries(rows.toList(),complete)))

    @Test fun emptyAndPartialListing() {
        val p = analyze(complete=false)
        assertEquals(0,p.loaded)
        assertEquals(BigInteger.ZERO,p.knownBytes)
        assertTrue(p.buckets.isEmpty())
        assertFalse(p.complete)
    }

    @Test fun kindsAndKnownBytesAccountForEveryLoadedRow() {
        val p = analyze(row("a","image/png",4),row("b","video/mp4",8),
            row("c","audio/flac",16),row("d","application/zip",32),
            row("e","application/pdf",64),row("f","application/vnd.android.package-archive",128),
            row("g","application/octet-stream",256),row("folder","vnd.android.document/directory",100),
            row("unknown",null,50))
        assertEquals(9,p.loaded)
        assertEquals(7,p.files)
        assertEquals(1,p.folders)
        assertEquals(1,p.unknownKind)
        assertEquals(BigInteger.valueOf(508),p.knownBytes)
        assertEquals(StorageKind.entries,p.buckets.map { it.kind })
    }

    @Test fun unknownAndZeroSizeAreNotConfused() {
        val p = analyze(row("zero",size=0),row("missing",size=null),row("known",size=7))
        assertEquals(1,p.emptyFiles)
        assertEquals(1,p.unknownSizes)
        assertEquals(BigInteger.valueOf(7),p.knownBytes)
        assertEquals(1,p.buckets.single().unknownSizes)
        assertEquals(listOf("known"),p.largest.map { it.documentId })
    }

    @Test fun mimeNotExtensionControlsClassification() {
        val p = analyze(row("a","IMAGE/PNG",name="malicious.zip"),
            row("b","application/octet-stream",name="fake.jpg"),
            row("c","application/x-7z-compressed"),row("d","text/x-kotlin"),
            row("e","application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        assertEquals(listOf(StorageKind.IMAGE,StorageKind.ARCHIVE,StorageKind.DOCUMENT,StorageKind.OTHER),
            p.buckets.map { it.kind })
        assertEquals(2,p.buckets.first { it.kind==StorageKind.DOCUMENT }.files)
    }

    @Test fun invalidMimeAndAmbiguousDirectoryMetadataExcluded() {
        val p = analyze(row("a","invalid",9),row("b","VND.ANDROID.DOCUMENT/DIRECTORY",99),
            row("c",null,10),row("d","vnd.android.document/directory",100))
        assertEquals(3,p.unknownKind)
        assertEquals(1,p.folders)
        assertEquals(0,p.files)
        assertEquals(BigInteger.ZERO,p.knownBytes)
    }

    @Test fun overflowDoesNotWrapOrLoseDeclaredBytes() {
        val p = analyze(row("a",size=Long.MAX_VALUE),row("b",size=Long.MAX_VALUE),
            row("c","image/png",Long.MAX_VALUE))
        assertEquals(BigInteger.valueOf(Long.MAX_VALUE).multiply(BigInteger.valueOf(3)),p.knownBytes)
        assertEquals(BigInteger.valueOf(Long.MAX_VALUE).shiftLeft(1),
            p.buckets.first { it.kind==StorageKind.DOCUMENT }.knownBytes)
    }

    @Test fun largestBoundAndStableTieOrdering() {
        val rows = List(12) { row("id"+it.toString().padStart(2,'0'),size=100) }.reversed()
        val p = analyze(*rows.toTypedArray())
        assertEquals(10,p.largest.size)
        assertEquals((0..9).map { "id"+it.toString().padStart(2,'0') },p.largest.map { it.documentId })
        assertSame(rows.last(),p.largest.first())
    }

    @Test fun descendingSizeAndNoDirectoryOrUnknownSizes() {
        val p = analyze(row("small",size=1),row("large",size=100),row("mid",size=10),
            row("d","vnd.android.document/directory",Long.MAX_VALUE),row("u",size=null))
        assertEquals(listOf("large","mid","small"),p.largest.map { it.documentId })
    }

    @Test fun duplicateIdentityAndOversizedSnapshotRejected() {
        val a = row("a")
        assertNull(StorageAnalysis.analyze(DirectoryResult.Entries(listOf(a,a.copy()),true)))
        assertNull(StorageAnalysis.analyze(DirectoryResult.Entries(List(513) { row("id$it") },true)))
    }

    @Test fun fullBoundExactTotalsAndBucketReconciliation() {
        val rows = List(512) { row("id$it",if(it%2==0) "image/png" else "text/plain",Long.MAX_VALUE) }
        val p = analyze(*rows.toTypedArray())
        assertEquals(512,p.files)
        assertEquals(p.loaded,p.files+p.folders+p.unknownKind)
        assertEquals(p.files,p.buckets.sumOf { it.files })
        assertEquals(BigInteger.valueOf(Long.MAX_VALUE).multiply(BigInteger.valueOf(512)),p.knownBytes)
        assertEquals(p.knownBytes,p.buckets.fold(BigInteger.ZERO) { n,b -> n+b.knownBytes })
    }

    @Test fun boundedTopMatchesFullSortWithMixedSizesTiesAndInputOrders() {
        val rows = List(DirectoryListing.MAX_ENTRIES) { i ->
            val size = when (i % 17) {
                0 -> null
                1 -> 0L
                2 -> Long.MAX_VALUE
                3 -> 100L
                else -> ((i * 97) % 29).toLong()
            }
            row("id"+i.toString().padStart(3,'0'),
                mime=when (i % 19) {
                    0 -> null
                    1 -> "vnd.android.document/directory"
                    else -> "text/plain"
                },size=size)
        }
        val expected = rows.filter { StorageAnalysis.kindOf(it) != null &&
            (it.sizeBytes ?: 0L) > 0L }
            .sortedWith(compareByDescending<DirectoryEntry> { requireNotNull(it.sizeBytes) }
                .thenBy { it.documentId }).take(StorageAnalysis.MAX_LARGEST)
        for (input in listOf(rows,rows.reversed(),rows.shuffled(kotlin.random.Random(2026)))) {
            val actual = analyze(*input.toTypedArray()).largest
            assertEquals(expected,actual)
            for (i in expected.indices) assertSame(expected[i],actual[i])
        }
        // Ensure equal-size candidates cannot crowd out larger arrivals.
        val mixed = List(512) { i -> row("mixed-$i",size=(i%23+1).toLong()) }
        val sorted = mixed.sortedWith(compareByDescending<DirectoryEntry> { requireNotNull(it.sizeBytes) }
            .thenBy { it.documentId }).take(StorageAnalysis.MAX_LARGEST)
        assertEquals(sorted,analyze(*mixed.toTypedArray()).largest)
    }

    @Test fun categoryActionsMatchExactlyTheReportedLoadedFiles() {
        val rows=listOf(row("i","image/png"),row("v","video/mp4"),
            row("a","audio/flac"),row("z","application/zip"),row("d","text/plain"),
            row("p","application/vnd.android.package-archive"),
            row("o","application/octet-stream"),row("invalid","bad mime"),
            row("unknown",null),row("folder","vnd.android.document/directory"))
        val listing=DirectoryResult.Entries(rows,false)
        val report=requireNotNull(StorageAnalysis.analyze(listing))
        val prepared=EntryView.Prepared(rows,java.util.Locale.ENGLISH)
        assertEquals(StorageKind.entries,report.buckets.map { it.kind })
        for (bucket in report.buckets) {
            val selected=prepared.select("",EntryOrder.NAME_ASC,EntryFilter.fromStorageKind(bucket.kind))
            assertEquals(bucket.files,selected.size)
            assertSame(rows[bucket.kind.ordinal],selected.single())
        }
    }
}
