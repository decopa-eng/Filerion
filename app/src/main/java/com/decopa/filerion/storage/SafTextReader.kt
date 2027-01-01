package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.PlainTextPreview
import com.decopa.filerion.core.TextPreview
import java.io.IOException

class SafTextReader(context: Context) {
    private val scoped = SafScopedReader(context)

    internal fun readUtf16(tree: Uri,parentId: String?,entry: DirectoryEntry,
                           snapshot: DirectoryResult.Entries,cancellation: CancellationSignal): TextPreview {
        if (!PlainTextPreview.eligible(entry,snapshot) && !PlainTextPreview.literalSourceEligible(entry,snapshot))
            throw IOException("Unsupported UTF-16 preview")
        return scoped.read(tree,parentId,entry,snapshot,cancellation) { open,stopped,size ->
            PlainTextPreview.readUtf16WithDigest(open,size,stopped)
        }
    }

    internal fun readLiteralSource(tree: Uri, parentId: String?, entry: DirectoryEntry,
                                   snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): TextPreview {
        if (!PlainTextPreview.literalSourceEligible(entry,snapshot)) throw IOException("Unsupported literal source preview")
        return scoped.read(tree,parentId,entry,snapshot,cancellation) { open, stopped, observedSize ->
            PlainTextPreview.readWithDigest(open,observedSize,stopped)
        }
    }

    fun read(tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): TextPreview {
        if (!PlainTextPreview.eligible(entry, snapshot)) throw IOException("Unsupported text preview")
        return scoped.read(tree, parentId, entry, snapshot, cancellation) { open, cancelled, observedSize ->
            PlainTextPreview.readWithDigest(open, observedSize, cancelled)
        }
    }
}
