package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.BinaryPreview
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.HexPreview
import java.io.IOException

internal class SafBinaryReader(context: Context) {
    private val scoped = SafScopedReader(context)

    fun read(tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): HexPreview {
        if (!BinaryPreview.eligible(entry,snapshot)) throw IOException("Unsupported binary preview")
        return scoped.read(tree,parentId,entry,snapshot,cancellation) { open, cancelled, observedSize ->
            BinaryPreview.readWithDigest(open,observedSize,cancelled)
        }
    }
}
