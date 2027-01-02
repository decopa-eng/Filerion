package com.decopa.filerion.core

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption

internal object AudioPreviewPolicy {
    const val MAX_BYTES = 64L * 1024 * 1024
    const val MAX_VIDEO_BYTES = 128L * 1024 * 1024
    const val MAX_VIDEO_EDGE = 1920
    const val MAX_VIDEO_PIXELS = 1920L * 1080
    const val MAX_DURATION_MS = 2 * 60 * 60 * 1000
    const val SEEK_STEP_MS = 10000
    private val types = setOf("audio/mpeg","audio/mp4","audio/aac","audio/flac","audio/x-flac",
        "audio/wav","audio/x-wav","audio/wave","audio/ogg","audio/opus")
    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        entry.mimeType in types && DirectoryListing.containsUniqueRow(entry,listing) && !entry.isDirectory &&
            (entry.sizeBytes == null || entry.sizeBytes in 1L..MAX_BYTES)
    private val videoTypes = setOf("video/mp4","video/webm","video/3gpp","video/x-matroska")
    fun videoEligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        entry.mimeType in videoTypes && DirectoryListing.containsUniqueRow(entry,listing) && !entry.isDirectory &&
            (entry.sizeBytes == null || entry.sizeBytes in 1L..MAX_VIDEO_BYTES)
    fun validVideoSize(width: Int,height: Int): Boolean =
        width in 1..MAX_VIDEO_EDGE && height in 1..MAX_VIDEO_EDGE &&
            width.toLong()*height <= MAX_VIDEO_PIXELS
    fun validVideoTracks(duration: Int,total: Int,audio: Int,video: Int,width: Int,height: Int): Boolean =
        duration in 1..MAX_DURATION_MS && total in 1..16 && audio in 0..1 && video == 1 && audio+video <= total &&
            validVideoSize(width,height)
    /** Extractor metadata may omit duration (or report 0/-1 for unknown).
     * Do not treat an unknown duration as a valid playback duration: the
     * prepared player's existing positive-duration check is still mandatory.
     * Known out-of-budget values and wrong track topology fail before a player
     * is created. This is not device decoder capability qualification. */
    fun validAudioPreflight(total: Int,audio: Int,video: Int,durationUs: Long?): Boolean =
        total in 1..16 && audio == 1 && video == 0 &&
            (durationUs == null || durationUs in -1L..MAX_DURATION_MS.toLong()*1000L)

    fun validTracks(duration: Int, total: Int, audio: Int, video: Int): Boolean =
        duration in 1..MAX_DURATION_MS && total in 1..16 && audio == 1 && video == 0
    fun seek(position: Int, duration: Int, forward: Boolean): Int {
        require(duration in 1..MAX_DURATION_MS)
        val delta = if (forward) SEEK_STEP_MS else -SEEK_STEP_MS
        return (position.coerceIn(0,duration).toLong()+delta).coerceIn(0L,duration.toLong()).toInt()
    }
}

/** One-shot foreground preparation. Video needs both a data source and a
 * live surface; late callbacks cannot restart a closed session. Main thread only. */
internal class MediaPreparationGate(private val video: Boolean) {
    var surfaceReady = false
        private set
    private var sourceReady = false
    private var started = false
    private var closed = false

    fun surfaceAvailable(ready: Boolean) {
        if (!closed) surfaceReady = ready
    }
    fun sourceAttached() {
        if (!closed) sourceReady = true
    }
    fun takeStart(): Boolean {
        if (closed || started || !sourceReady || (video && !surfaceReady)) return false
        started = true
        return true
    }
    fun close() {
        closed = true
        surfaceReady = false
        sourceReady = false
    }
}

/** Disposable private slot; only an already-open read-only handle can escape.
 * The caller owns the handle on success, otherwise it is closed here. */
internal class AudioPreviewWorkspace(private val directory: Path) {
    private val slot = directory.resolve("preview.audio")
    private var busy = false
    init {
        Files.createDirectories(directory)
        require(Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS))
    }
    private fun clear() {
        if (!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS)) throw IOException("Invalid audio workspace")
        if (Files.notExists(slot,LinkOption.NOFOLLOW_LINKS)) return
        if (!Files.isRegularFile(slot,LinkOption.NOFOLLOW_LINKS)) throw IOException("Invalid audio slot")
        Files.delete(slot)
    }
    @Synchronized
    fun clearDisposable(cancelled: () -> Boolean = { false }): Boolean {
        if (busy) throw IOException("Audio preview active")
        return PreviewSlotCleanup.clear(directory,PreviewSlotCleanup.Slot.AUDIO,cancelled)
    }

    @Synchronized
    fun <T : Closeable> open(source: () -> InputStream, expected: Long?, cancelled: () -> Boolean,
                              maxBytes: Long = AudioPreviewPolicy.MAX_BYTES, handle: (Path) -> T): T {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        if (busy || maxBytes !in 1L..AudioPreviewPolicy.MAX_VIDEO_BYTES ||
            (expected != null && expected !in 1L..maxBytes))
            throw IOException("Audio workspace unavailable")
        busy = true
        var owned: T? = null
        try {
            check()
            Files.newDirectoryStream(directory).use { entries ->
                for (path in entries) if (path != slot) throw IOException("Unexpected audio workspace entry")
            }
            clear()
            var created = false
            var failure: Throwable? = null
            try {
                val evidence = StagedCopy.verify(source,{
                    Files.newOutputStream(slot,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,
                        LinkOption.NOFOLLOW_LINKS).also { created = true }
                },{ Files.newInputStream(slot,LinkOption.NOFOLLOW_LINKS) },
                    maxBytes,expected,cancelled)
                if (evidence.bytes == 0L) throw IOException("Empty audio source")
                check()
                owned = handle(slot)
                check()
            } catch (t: Throwable) { failure = t; throw t }
            finally {
                if (created) try { clear() } catch (e: Exception) {
                    val original = failure
                    if (original != null) original.addSuppressed(e) else throw e
                }
            }
            check()
            return requireNotNull(owned).also { owned = null }
        } finally {
            busy = false
            owned?.let { runCatching { it.close() } }
        }
    }
}
