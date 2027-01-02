package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import com.decopa.filerion.core.AudioPreviewPolicy
import com.decopa.filerion.core.AudioPreviewWorkspace
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import java.io.IOException

internal object AppAudioPreview {
    private var instance: AudioPreviewWorkspace? = null
    @Synchronized private fun workspace(context: Context): AudioPreviewWorkspace =
        instance ?: AudioPreviewWorkspace(context.noBackupFilesDir.toPath().resolve("audio-preview-v1"))
            .also { instance = it }

    @Synchronized fun clearDisposable(context: Context,cancelled: () -> Boolean = { false }): Boolean =
        instance?.clearDisposable(cancelled) ?: com.decopa.filerion.core.PreviewSlotCleanup.clear(
            context.noBackupFilesDir.toPath().resolve(com.decopa.filerion.core.PreviewSlotCleanup.Slot.AUDIO.directory),
            com.decopa.filerion.core.PreviewSlotCleanup.Slot.AUDIO,cancelled)

    fun read(context: Context, tree: Uri, parentId: String?, entry: DirectoryEntry,
             listing: DirectoryResult.Entries, cancellation: CancellationSignal,
             video: Boolean = false): ParcelFileDescriptor {
        if (!(if (video) AudioPreviewPolicy.videoEligible(entry,listing) else AudioPreviewPolicy.eligible(entry,listing)))
            throw IOException("Media not eligible")
        var owned: ParcelFileDescriptor? = null
        try {
            val result = SafScopedReader(context).read(tree,parentId,entry,listing,cancellation) { open,stopped,size ->
                workspace(context).open(open,size,stopped,
                    if (video) AudioPreviewPolicy.MAX_VIDEO_BYTES else AudioPreviewPolicy.MAX_BYTES) { path ->
                    ParcelFileDescriptor.open(path.toFile(),ParcelFileDescriptor.MODE_READ_ONLY)
                }.also { owned = it }
            }
            inspectMedia(result,cancellation,video)
            // Preflight uses only the verified private stage. Recheck the
            // provider scope and metadata after the native call in both modes.
            SafScopedReader(context).withVerifiedTarget(tree,parentId,entry,listing,cancellation) { _,_ -> Unit }
            cancellation.throwIfCanceled()
            owned = null
            return result
        } finally { owned?.let { runCatching { it.close() } } }
    }

    /** Metadata preflight before a player/surface is created. Platform extractor
     * resource use and native parsing still require device qualification. */
    private fun inspectMedia(fd: ParcelFileDescriptor,cancellation: CancellationSignal,videoMode: Boolean) {
        val extractor = MediaExtractor()
        try {
            cancellation.throwIfCanceled()
            extractor.setDataSource(fd.fileDescriptor)
            val count = extractor.trackCount
            if (count !in 1..16) throw IOException("Unsupported media track count")
            var audio = 0
            var video = 0
            var audioDurationUs: Long? = null
            for (index in 0 until count) {
                cancellation.throwIfCanceled()
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: throw IOException("Missing track MIME")
                if (mime.startsWith("audio/")) {
                    audio++
                    if (!videoMode && format.containsKey(MediaFormat.KEY_DURATION))
                        audioDurationUs = format.getLong(MediaFormat.KEY_DURATION)
                }
                if (mime.startsWith("video/")) {
                    video++
                    if (!videoMode) throw IOException("Video track in audio preview")
                    if (!format.containsKey(MediaFormat.KEY_WIDTH) || !format.containsKey(MediaFormat.KEY_HEIGHT) ||
                        !AudioPreviewPolicy.validVideoSize(format.getInteger(MediaFormat.KEY_WIDTH),
                            format.getInteger(MediaFormat.KEY_HEIGHT))) throw IOException("Video dimensions exceed bound")
                    if (!format.containsKey(MediaFormat.KEY_DURATION) ||
                        format.getLong(MediaFormat.KEY_DURATION) !in 1L..AudioPreviewPolicy.MAX_DURATION_MS.toLong()*1000L)
                        throw IOException("Video duration outside bound")
                }
            }
            if (videoMode) {
                if (video != 1 || audio > 1) throw IOException("Unsupported media tracks")
            } else if (!AudioPreviewPolicy.validAudioPreflight(count,audio,video,audioDurationUs))
                throw IOException("Unsupported audio tracks or duration")
            cancellation.throwIfCanceled()
        } finally { extractor.release() }
    }
}
