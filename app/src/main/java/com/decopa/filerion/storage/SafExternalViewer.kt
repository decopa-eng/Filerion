package com.decopa.filerion.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.ExternalViewPolicy
import java.io.IOException

/** Prepare a single exact document view intent. Never launches or persists a grant. */
class SafExternalViewer(context: Context) {
    private val scoped = SafScopedReader(context)

    fun prepare(tree: Uri, parentId: String?, entry: DirectoryEntry,
                snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): Intent {
        if (!ExternalViewPolicy.eligible(entry, snapshot)) throw IOException("Unsupported external view")
        val mime = entry.mimeType ?: throw IOException("Missing MIME")
        return scoped.withVerifiedTarget(tree, parentId, entry, snapshot, cancellation) { target, _ ->
            // A fresh ACTION_VIEW contains only one document URI and read permission.
            // No tree-root URI, prefix/write/persistable flag, extra URI or explicit package.
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(target, mime)
                flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            }
        }
    }
}
