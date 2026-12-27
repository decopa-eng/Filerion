package com.decopa.filerion.core
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

fun main() {
    var passed = 0
    fun succeeds(action: () -> Unit) { action(); passed++ }
    fun denies(action: () -> Unit) {
        try { action() } catch (_: IOException) { passed++; return }
        error("Expected IOException")
    }
    fun fixture(action: (Path) -> Unit) {
        val dir = Files.createTempDirectory("quota-fixture-")
        try { action(dir) } finally { Files.walk(dir).use { files -> files.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) } } }
    }
    for (length in 1..256) fixture { dir ->
        Files.write(dir.resolve("stage"), ByteArray(100))
        val journal = Files.write(dir.resolve("journal"), ByteArray(length))
        succeeds { WorkspaceQuota(612, 3).admitExternalPublication(dir, journal) }
        denies { WorkspaceQuota(611, 3).admitExternalPublication(dir, journal) }
        denies { WorkspaceQuota(612, 3).admit(dir, 0) }
        Files.write(dir.resolve("unknown"), ByteArray(7))
        denies { WorkspaceQuota(619, 3).admitExternalPublication(dir, journal) }
        succeeds { WorkspaceQuota(619, 4).admitExternalPublication(dir, journal) }
        denies { WorkspaceQuota(618, 4).admitExternalPublication(dir, journal) }
    }
    for (length in listOf(0,257,512)) fixture { dir ->
        val journal = Files.write(dir.resolve("journal"), ByteArray(length))
        denies { WorkspaceQuota(4096, 8).admitExternalPublication(dir, journal) }
    }
    fixture { dir ->
        val journal = Files.write(dir.resolve("journal"), ByteArray(128))
        Files.createSymbolicLink(dir.resolve("alias"), journal)
        denies { WorkspaceQuota(4096, 8).admitExternalPublication(dir, journal) }
        denies { WorkspaceQuota(4096, 8).admitExternalPublication(dir, dir.resolve("alias")) }
        Files.delete(dir.resolve("alias"))
        Files.createDirectory(dir.resolve("nested"))
        denies { WorkspaceQuota(4096, 8).admitExternalPublication(dir, journal) }
        denies { WorkspaceQuota(4096, 8).admitExternalPublication(dir, dir.resolve("absent")) }
    }
    fixture { dir ->
        succeeds { WorkspaceQuota(515, 3).admit(dir, 3) }
        denies { WorkspaceQuota(514, 3).admit(dir, 3) }
        denies { WorkspaceQuota(Long.MAX_VALUE, 3).admit(dir, Long.MAX_VALUE) }
    }
    println("LOCAL_QUOTA_ASSERTIONS $passed passed")
}
