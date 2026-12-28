package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.SqliteHeader
import com.decopa.filerion.core.SqliteHeaderPreview
import java.io.IOException

internal class SafSqliteHeaderReader(context: Context) {
    private val scoped = SafScopedReader(context)
    fun read(tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): SqliteHeader {
        if (!SqliteHeaderPreview.eligible(entry,snapshot)) throw IOException("Unsupported SQLite inspection")
        return scoped.read(tree,parentId,entry,snapshot,cancellation) { open,cancelled,observedSize ->
            SqliteHeaderPreview.readObserved(open,observedSize,cancelled)
        }
    }
}
