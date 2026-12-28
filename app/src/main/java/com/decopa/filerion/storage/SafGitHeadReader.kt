package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.GitHeadPreview
import java.io.IOException

internal class SafGitHeadReader(context: Context) {
    private val scoped = SafScopedReader(context)
    fun read(tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): GitHeadPreview.Head {
        if (!GitHeadPreview.eligible(entry,snapshot)) throw IOException("Unsupported HEAD inspection")
        return scoped.read(tree,parentId,entry,snapshot,cancellation) { open,cancelled,observedSize ->
            GitHeadPreview.readObserved(open,observedSize,cancelled)
        }
    }
}
