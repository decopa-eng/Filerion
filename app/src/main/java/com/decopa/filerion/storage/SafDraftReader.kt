package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.TextDraft
import com.decopa.filerion.core.TextDraftPolicy
import java.io.IOException

internal class SafDraftReader(context: Context) {
    private val scoped = SafScopedReader(context)

    fun read(tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): TextDraft {
        if (!TextDraftPolicy.eligible(entry, snapshot)) throw IOException("Unsupported draft")
        return scoped.read(tree, parentId, entry, snapshot, cancellation) { source, cancelled, observedSize ->
            TextDraftPolicy.read(source, observedSize, cancelled)
        }
    }
}
