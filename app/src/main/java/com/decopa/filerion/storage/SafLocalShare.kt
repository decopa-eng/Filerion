package com.decopa.filerion.storage

import android.content.ClipData
import android.content.Intent
import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.LocalSharePolicy
import java.io.IOException

/** No file copy, implicit selection, prefix grant, write or persistent grant.
 * Only the explicit system chooser may hand off these exact document URIs. */
internal class SafLocalShare(context: Context) {
    private val scoped = SafScopedReader(context)

    fun prepare(tree: Uri,parentId: String?,chosen: List<DirectoryEntry>,
                snapshot: DirectoryResult.Entries,cancellation: CancellationSignal): Intent {
        val mime = LocalSharePolicy.mime(chosen,snapshot) ?: throw IOException("Invalid share selection")
        val targets = ArrayList<Uri>(chosen.size)
        for (entry in chosen) {
            cancellation.throwIfCanceled()
            targets.add(scoped.withVerifiedTarget(tree,parentId,entry,snapshot,cancellation) { target,_ -> target })
        }
        if (targets.toSet().size != targets.size) throw IOException("Ambiguous share target")
        // Earlier observations must still match after preparing the full set.
        for ((index,entry) in chosen.withIndex()) {
            scoped.withVerifiedTarget(tree,parentId,entry,snapshot,cancellation) { target,_ ->
                if (target != targets[index]) throw IOException("Share target changed")
            }
        }
        cancellation.throwIfCanceled()
        return Intent(if (targets.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = mime
            clipData = ClipData("FILERION",arrayOf(mime),ClipData.Item(targets.first())).apply {
                for (target in targets.drop(1)) addItem(ClipData.Item(target))
            }
            if (targets.size == 1) putExtra(Intent.EXTRA_STREAM,targets.first())
            else putParcelableArrayListExtra(Intent.EXTRA_STREAM,targets)
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        }
    }
}
