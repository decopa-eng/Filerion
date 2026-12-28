package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.FileChecksum
import com.decopa.filerion.core.StagedCopyEvidence

internal class SafChecksumReader(context: Context) {
    private val scoped = SafScopedReader(context)
    fun read(tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): StagedCopyEvidence =
        scoped.read(tree,parentId,entry,snapshot,cancellation) { open, cancelled, observedSize ->
            FileChecksum.readObserved(entry,snapshot,observedSize,open,cancelled)
        }
}
