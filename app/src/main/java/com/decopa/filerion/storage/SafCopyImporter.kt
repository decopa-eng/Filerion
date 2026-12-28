package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.PrivateCopyStager
import com.decopa.filerion.core.PrivateStageReceipt
import com.decopa.filerion.core.TransferProgress
import java.io.IOException
import java.util.UUID

/**
 * Import exactly one observed SAF file to the trusted app-private staging service.
 * Used by the explicit bounded new-document export flow.
 * No external writes, source removal, or version/durability guarantee.
 */
internal class SafCopyImporter(context: Context, private val stager: PrivateCopyStager) {
    private val scoped = SafScopedReader(context)

    fun stage(tree: Uri, parentId: String?, entry: DirectoryEntry,
              snapshot: DirectoryResult.Entries, operationId: UUID,
              maxBytes: Long, cancellation: CancellationSignal,
              progress: (TransferProgress) -> Unit = {}): PrivateStageReceipt {
        require(maxBytes >= 0)
        if (entry.isDirectory || entry.mimeType == null || snapshot.entries.none { it === entry }) {
            throw IOException("Unobserved or unsupported source")
        }
        if (entry.sizeBytes != null && entry.sizeBytes > maxBytes) throw IOException("Source exceeds bound")
        cancellation.throwIfCanceled()
        return stager.stageScopedObservedLength(operationId, maxBytes, entry.sizeBytes, { cancellation.isCanceled }, progress) { consume ->
            scoped.read(tree, parentId, entry, snapshot, cancellation, consume)
        }
    }
}
