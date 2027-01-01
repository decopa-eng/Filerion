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
    const val MAX_DURATION_MS = 2 * 60 * 60 * 1000
    const val SEEK_STEP_MS = 10000
    private val types = setOf("audio/mpeg","audio/mp4","audio/aac","audio/flac","audio/x-flac",
        "audio/wav","audio/x-wav","audio/wave","audio/ogg","audio/opus")
    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        entry.mimeType in types && FileChecksum.eligible(entry,listing) &&
            (entry.sizeBytes == null || entry.sizeBytes in 1L..MAX_BYTES)
    fun validTracks(duration: Int, total: Int, audio: Int, video: Int): Boolean =
        duration in 1..MAX_DURATION_MS && total in 1..16 && audio == 1 && video == 0
    fun seek(position: Int, duration: Int, forward: Boolean): Int {
        require(duration in 1..MAX_DURATION_MS)
        val delta = if (forward) SEEK_STEP_MS else -SEEK_STEP_MS
        return (position.coerceIn(0,duration).toLong()+delta).coerceIn(0L,duration.toLong()).toInt()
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
    fun <T : Closeable> open(source: () -> InputStream, expected: Long?, cancelled: () -> Boolean,
                              handle: (Path) -> T): T {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        if (busy || (expected != null && expected !in 1L..AudioPreviewPolicy.MAX_BYTES))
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
                    AudioPreviewPolicy.MAX_BYTES,expected,cancelled)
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
