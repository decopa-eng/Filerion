package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.DuplicateReport
import com.decopa.filerion.core.DuplicateScan
import com.decopa.filerion.core.StagedCopy

/** All reads remain within the observed folder and the existing transient read grant. */
internal class SafDuplicateScanner(context: Context) {
    private val scoped = SafScopedReader(context)
    fun scan(tree: Uri, parentId: String?, snapshot: DirectoryResult.Entries,
             cancellation: CancellationSignal): DuplicateReport =
        DuplicateScan.scan(snapshot, { cancellation.isCanceled }) { entry, buffer ->
            scoped.read(tree, parentId, entry, snapshot, cancellation) { source, cancelled ->
                StagedCopy.hashExact(source, requireNotNull(entry.sizeBytes), buffer, cancelled)
            }
        }
}
