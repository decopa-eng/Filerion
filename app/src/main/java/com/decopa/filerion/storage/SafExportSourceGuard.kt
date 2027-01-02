package com.decopa.filerion.storage

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.CancellationSignal
import android.os.Process
import android.provider.DocumentsContract
import com.decopa.filerion.core.ExportSourceScope
import java.io.IOException

/** Source bytes were already staged. Revalidate the exact retained scope
 * before external publication, then check current local permissions during
 * publication. Does not claim a stable source version or a grant lease. */
internal class SafExportSourceGuard(private val context: Context,
                                    source: ExportSourceScope<Uri>,
                                    private val cancellation: CancellationSignal) {
    private val tree = source.root
    private val authority = tree.authority ?: throw IOException("Missing source authority")
    private val root = DocumentsContract.getTreeDocumentId(tree)
    init {
        if (tree.scheme != "content" || !DocumentsContract.isTreeUri(tree) ||
            tree != DocumentsContract.buildTreeDocumentUri(authority,root))
            throw IOException("Invalid export source tree")
    }
    private val scopes = source.observedScopes(authority,root)
        ?: throw IOException("Missing or mismatched source observation")
    private val uris = scopes.flatMap { it.documentIds }.distinct().associateWith {
        DocumentsContract.buildDocumentUriUsingTree(tree,it)
    }
    private var denied = false

    private fun readable(uri: Uri): Boolean =
        context.checkUriPermission(uri,Process.myPid(),Process.myUid(),
            Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Called on the existing publication worker only. Check shared
     * ancestors once per local observation, not once per source row. */
    fun grantsPresent(): Boolean {
        if (denied || cancellation.isCanceled || Thread.currentThread().isInterrupted) return false
        val granted = try { readable(tree) && uris.values.all(::readable) }
            catch (_: RuntimeException) { false }
        if (!granted) denied = true
        return granted && !cancellation.isCanceled && !Thread.currentThread().isInterrupted
    }

    fun requireCurrentContainment() {
        if (!grantsPresent()) throw SecurityException("Export source grant unavailable")
        // Deduplicate positive containment observations only inside this
        // admission call. No result is cached across picker or operations.
        val checked = HashSet<Pair<String,String>>()
        for (scope in scopes) {
            if (!scope.permits(
                    treeGranted = { cancellation.throwIfCanceled(); !denied && readable(tree) },
                    documentGranted = { id -> cancellation.throwIfCanceled(); readable(uris.getValue(id)) },
                    childOf = { parent,child ->
                        cancellation.throwIfCanceled()
                        val pair = parent to child
                        if (pair in checked) true
                        else DocumentsContract.isChildDocument(context.contentResolver,
                            uris.getValue(parent),uris.getValue(child)).also { if (it) checked.add(pair) }
                    })) {
                denied = true
                throw SecurityException("Export source outside observed scope")
            }
        }
        if (!grantsPresent()) throw SecurityException("Export source grant unavailable")
    }
}
