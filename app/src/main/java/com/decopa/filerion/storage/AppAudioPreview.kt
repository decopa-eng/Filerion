package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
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

    fun read(context: Context, tree: Uri, parentId: String?, entry: DirectoryEntry,
             listing: DirectoryResult.Entries, cancellation: CancellationSignal): ParcelFileDescriptor {
        if (!AudioPreviewPolicy.eligible(entry,listing)) throw IOException("Audio not eligible")
        var owned: ParcelFileDescriptor? = null
        try {
            val result = SafScopedReader(context).read(tree,parentId,entry,listing,cancellation) { open,stopped,size ->
                workspace(context).open(open,size,stopped) { path ->
                    ParcelFileDescriptor.open(path.toFile(),ParcelFileDescriptor.MODE_READ_ONLY)
                }.also { owned = it }
            }
            owned = null
            return result
        } finally { owned?.let { runCatching { it.close() } } }
    }
}
