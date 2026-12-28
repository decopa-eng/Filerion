package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.SplitManifestPreview
import com.decopa.filerion.core.SplitMerge

internal class SafSplitManifestReader(context: Context) {
    private val scoped = SafScopedReader(context)
    fun read(tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): SplitMerge.Manifest =
        scoped.read(tree,parentId,entry,snapshot,cancellation) { open,cancelled,observedSize ->
            SplitManifestPreview.readObserved(entry,snapshot,observedSize,open,cancelled)
        }
}
