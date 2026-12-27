package com.decopa.filerion.core

import java.math.BigInteger
import kotlin.random.Random

fun main() {
    var checks = 0
    fun verify(ok: Boolean) { check(ok); checks++ }
    val random = Random(27)
    val types = listOf("IMAGE/PNG", "video/mp4", "audio/flac", "application/zip", "text/plain",
        "application/vnd.android.package-archive", "application/octet-stream", null, "invalid",
        "vnd.android.document/directory", "VND.ANDROID.DOCUMENT/DIRECTORY")
    repeat(1000) { iteration ->
        val rows = List(random.nextInt(513)) { i ->
            DirectoryEntry("id" + i.toString().padStart(3, '0'), "name.zip", types.random(random),
                listOf(null, 0L, 1L, Long.MAX_VALUE, random.nextLong(1L, 1000000000L)).random(random), null)
        }
        val complete = iteration % 2 == 0
        val report = requireNotNull(StorageAnalysis.analyze(DirectoryResult.Entries(rows, complete)))
        val files = rows.filter { it.mimeType in types.take(7) }
        val total = files.mapNotNull { it.sizeBytes }.fold(BigInteger.ZERO) { n, x -> n + BigInteger.valueOf(x) }
        verify(report.loaded == rows.size && report.complete == complete)
        verify(report.files == files.size && report.folders == rows.count { it.mimeType == types[9] })
        verify(report.unknownKind == report.loaded - report.files - report.folders)
        verify(report.knownBytes == total)
        verify(report.unknownSizes == files.count { it.sizeBytes == null } && report.emptyFiles == files.count { it.sizeBytes == 0L })
        verify(report.buckets.sumOf { it.files } == files.size && report.buckets.sumOf { it.unknownSizes } == report.unknownSizes)
        verify(report.buckets.fold(BigInteger.ZERO) { n, b -> n + b.knownBytes } == total)
        verify(report.buckets.all { bucket ->
            val group = rows.filter { it.mimeType == types[bucket.kind.ordinal] }
            bucket.files == group.size && bucket.knownBytes == group.mapNotNull { it.sizeBytes }
                .fold(BigInteger.ZERO) { n, x -> n + BigInteger.valueOf(x) }
        })
        val largest = files.filter { (it.sizeBytes ?: 0L) > 0L }.sortedWith(
            compareByDescending<DirectoryEntry> { it.sizeBytes }.thenBy { it.documentId }).take(10)
        verify(report.largest.size == largest.size && report.largest.zip(largest).all { (a, b) -> a === b })
    }
    val full = List(512) { DirectoryEntry("id$it", "name", "text/plain", Long.MAX_VALUE, null) }
    verify(StorageAnalysis.analyze(DirectoryResult.Entries(full, true))?.knownBytes == BigInteger.valueOf(Long.MAX_VALUE) * BigInteger.valueOf(512))
    verify(StorageAnalysis.analyze(DirectoryResult.Entries(full + full.first().copy(documentId = "extra"), true)) == null)
    verify(StorageAnalysis.analyze(DirectoryResult.Entries(listOf(full.first(), full.first().copy()), true)) == null)
    println("LOCAL_STORAGE_ASSERTIONS $checks passed")
}
