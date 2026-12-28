package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.CsvPreview
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import java.io.IOException

internal class SafCsvReader(context: Context) {
    private val scoped = SafScopedReader(context)
    fun read(tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal,
             separator: CsvPreview.Separator): CsvPreview.Observation {
        if (!CsvPreview.eligible(entry,snapshot)) throw IOException("Unsupported CSV preview")
        return scoped.read(tree,parentId,entry,snapshot,cancellation) { open,stopped,size ->
            CsvPreview.readWithSeparator(entry,snapshot,size,separator,open,stopped)
        }
    }
}
