package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/** Complete original archive bytes, already verified against the private
 * stage. Does not attest member payloads, authenticity or a stable provider. */
internal data class ArchivePreviewObservation<T>(val value: T, val evidence: StagedCopyEvidence)

internal object ZipPreviewPolicy {
    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        listing.entries.any { it === entry } && !entry.isDirectory &&
            (entry.mimeType == "application/zip" || entry.mimeType == "application/x-zip-compressed") &&
            (entry.sizeBytes == null || entry.sizeBytes in 22L..ZipMetadataIndex.MAX_ARCHIVE)
}

/** Dedicated disposable single-owner workspace, not a copy/recovery workspace.
 * Only the reserved slot is owned by this service. Its contents never represent
 * a committed user operation. An orphan from process death is disposable.
 * No arbitrary caller path, external file effect, extraction or journal.
 */
internal class ZipPreviewWorkspace(private val directory: Path) {
    private val slot = directory.resolve("preview.zip")
    private var busy = false
    init {
        Files.createDirectories(directory)
        require(Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
    }
    private fun check(cancelled: () -> Boolean) {
        if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
    }
    private fun clearSlot() {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) throw IOException("Invalid ZIP workspace")
        if (Files.notExists(slot, LinkOption.NOFOLLOW_LINKS)) return
        if (!Files.isRegularFile(slot, LinkOption.NOFOLLOW_LINKS)) throw IOException("Invalid ZIP preview slot")
        Files.delete(slot)
    }

    fun read(openSource: () -> InputStream, expectedBytes: Long?,
             cancelled: () -> Boolean = { false }): List<ZipMember> =
        readObservation(openSource,expectedBytes,cancelled).value

    @Synchronized
    fun readObservation(openSource: () -> InputStream, expectedBytes: Long?,
                        cancelled: () -> Boolean = { false }): ArchivePreviewObservation<List<ZipMember>> {
        if (busy) throw IOException("ZIP preview already active")
        if (expectedBytes != null && expectedBytes !in 22L..ZipMetadataIndex.MAX_ARCHIVE)
            throw IOException("ZIP preview size bound")
        busy = true
        try {
            check(cancelled)
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) throw IOException("Invalid ZIP workspace")
            Files.newDirectoryStream(directory).use { paths ->
                for (path in paths) {
                    if (path != slot) throw IOException("Unrecognized ZIP workspace entry")
                }
            }
            clearSlot()
            check(cancelled)
            var created = false
            var failure: Throwable? = null
            try {
                val evidence = StagedCopy.verify(openSource, {
                    Files.newOutputStream(slot, StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).also { created = true }
                }, { Files.newInputStream(slot, LinkOption.NOFOLLOW_LINKS) },
                    ZipMetadataIndex.MAX_ARCHIVE, expectedBytes, cancelled)
                val members = ZipMetadataIndex.readPrivate(slot, cancelled)
                StagedCopy.revalidate({ Files.newInputStream(slot, LinkOption.NOFOLLOW_LINKS) }, evidence, cancelled)
                check(cancelled)
                return ArchivePreviewObservation(members,evidence)
            } catch (t: Throwable) {
                failure = t
                throw t
            } finally {
                if (created) {
                    try { clearSlot() }
                    catch (cleanup: Exception) {
                        val original = failure
                        if (original != null) original.addSuppressed(cleanup) else throw cleanup
                    }
                }
            }
        } finally { busy = false }
    }
}
