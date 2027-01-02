package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption

internal object PdfPreviewPolicy {
    const val MAX_BYTES = 16L * 1024 * 1024
    const val MAX_PAGES = 10000
    const val MAX_WAIT_MILLIS = 20000L
    fun eligible(entry: DirectoryEntry, snapshot: DirectoryResult.Entries): Boolean =
        entry.mimeType == "application/pdf" && DirectoryListing.containsUniqueRow(entry,snapshot) &&
            (entry.sizeBytes == null || entry.sizeBytes in 1L..MAX_BYTES)

    /** Exact one-based decimal input, never a clipped or coerced page number. */
    fun pageIndex(input: String,count: Int): Int? {
        if (count !in 1..MAX_PAGES || input.length !in 1..5 ||
            input.any { it !in '0'..'9' }) return null
        val page = input.toIntOrNull() ?: return null
        return if (page in 1..count) page-1 else null
    }

    fun checkRenderDeadline(started: Long,now: Long) {
        if (started < 0 || now < started || now-started >= MAX_WAIT_MILLIS)
            throw IOException("PDF render timed out")
    }

    /** View geometry only. A magnified page reuses the same decoded bitmap.
     * Keep layout edges bounded even for exceptionally tall/narrow pages. */
    fun displayDimensions(width: Int,height: Int,viewportWidth: Int,enlarged: Boolean): PreviewDimensions {
        require(width in 1..ImagePreviewPolicy.MAX_OUTPUT_EDGE &&
            height in 1..ImagePreviewPolicy.MAX_OUTPUT_EDGE && viewportWidth > 0)
        val baseWidth = minOf(viewportWidth,
            (2048L*width/maxOf(width,height)).toInt().coerceAtLeast(1))
        val baseHeight = (baseWidth.toLong()*height/width).toInt().coerceAtLeast(1)
        val factor = if (enlarged) 2 else 1
        return PreviewDimensions(baseWidth*factor,baseHeight*factor)
    }

    fun checkPage(index: Int, count: Int) {
        if (count !in 1..MAX_PAGES || index !in 0 until count)
            throw IOException("PDF page outside preview bound")
    }
}

/** A single disposable, app-private no-backup slot; never a user operation.
 * The renderer receives a read-only descriptor, not a path or provider grant. */
internal class PdfPreviewWorkspace(private val directory: Path) {
    private val slot = directory.resolve("preview.pdf")
    private var busy = false
    init {
        Files.createDirectories(directory)
        require(Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS))
    }
    private fun clear() {
        if (!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS)) throw IOException("Invalid PDF workspace")
        if (Files.notExists(slot,LinkOption.NOFOLLOW_LINKS)) return
        if (!Files.isRegularFile(slot,LinkOption.NOFOLLOW_LINKS)) throw IOException("Invalid PDF slot")
        Files.delete(slot)
    }

    @Synchronized
    fun clearDisposable(cancelled: () -> Boolean = { false }): Boolean {
        if (busy) throw IOException("PDF preview active")
        return PreviewSlotCleanup.clear(directory,PreviewSlotCleanup.Slot.PDF,cancelled)
    }

    @Synchronized
    fun <T> read(open: () -> InputStream, expected: Long?, approved: StagedCopyEvidence?,
                 cancelled: () -> Boolean, action: (Path,StagedCopyEvidence) -> T): T {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        if (busy) throw IOException("PDF preview already active")
        busy = true
        try {
            if (expected != null && expected !in 1L..PdfPreviewPolicy.MAX_BYTES)
                throw IOException("PDF size outside bound")
            check()
            Files.newDirectoryStream(directory).use { paths ->
                for (path in paths) if (path != slot) throw IOException("Unexpected PDF workspace entry")
            }
            clear()
            var created = false
            var failure: Throwable? = null
            try {
                val evidence = StagedCopy.verify(open,{
                    Files.newOutputStream(slot,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,
                        LinkOption.NOFOLLOW_LINKS).also { created = true }
                },{ Files.newInputStream(slot,LinkOption.NOFOLLOW_LINKS) },
                    PdfPreviewPolicy.MAX_BYTES,expected,cancelled)
                if (evidence.bytes == 0L || (approved != null && approved != evidence))
                    throw IOException("PDF observation changed")
                check()
                val result = action(slot,evidence)
                check()
                return result
            } catch (t: Throwable) {
                failure = t
                throw t
            } finally {
                if (created) try { clear() } catch (e: Exception) {
                    val original = failure
                    if (original != null) original.addSuppressed(e) else throw e
                }
            }
        } finally { busy = false }
    }
}
