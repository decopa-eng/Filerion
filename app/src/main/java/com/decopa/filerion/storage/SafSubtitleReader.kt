package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.SubtitlePreview
import java.io.IOException

internal class SafSubtitleReader(context: Context) {
    private val scoped = SafScopedReader(context)

    fun readTimeline(tree: Uri, parentId: String?, entry: DirectoryEntry,
                     snapshot: DirectoryResult.Entries, cancellation: CancellationSignal,
                     encoding: SubtitlePreview.Encoding): SubtitlePreview.Timeline {
        if (!SubtitlePreview.playbackEligible(entry,snapshot)) throw IOException("Unsupported subtitle timeline")
        return scoped.read(tree,parentId,entry,snapshot,cancellation) { open,stopped,size ->
            SubtitlePreview.readTimeline(entry,snapshot,size,encoding,open,stopped)
        }
    }

    fun read(tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal,
             encoding: SubtitlePreview.Encoding): SubtitlePreview.Observation {
        if (!SubtitlePreview.eligible(entry,snapshot)) throw IOException("Unsupported subtitle preview")
        return scoped.read(tree,parentId,entry,snapshot,cancellation) { open,stopped,size ->
            SubtitlePreview.readWithEncoding(entry,snapshot,size,encoding,open,stopped)
        }
    }
}
