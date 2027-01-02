package com.decopa.filerion.storage

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.CancellationSignal
import android.os.Process
import android.provider.DocumentsContract
import com.decopa.filerion.core.CreationSupport
import com.decopa.filerion.core.DestinationAdmission
import com.decopa.filerion.core.DestinationIdentity
import com.decopa.filerion.core.DestinationObservation
import com.decopa.filerion.core.DestinationPreflight
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.TreeReadScope
import java.io.IOException

/** Read-only SAF destination preflight; generic SAF is not qualified for exclusive creation. */
internal class SafDestinationInspector(private val context: Context) {
    private fun granted(uri: Uri, flag: Int): Boolean =
        context.checkUriPermission(uri, Process.myPid(), Process.myUid(), flag) ==
            PackageManager.PERMISSION_GRANTED

    fun inspect(tree: Uri, folderId: String?, parentId: String?, requestedName: String,
                bytes: Long, cancellation: CancellationSignal): DestinationAdmission {
        require(bytes >= 0)
        if (tree.scheme != "content" || !DocumentsContract.isTreeUri(tree)) {
            throw IOException("Invalid destination tree")
        }
        val authority = tree.authority ?: throw IOException("Missing destination authority")
        val root = DocumentsContract.getTreeDocumentId(tree)
        if (tree != DocumentsContract.buildTreeDocumentUri(authority,root))
            throw IOException("Noncanonical destination tree")
        val scope = TreeReadScope.resolve(root,folderId,parentId)
            ?: throw IOException("Invalid destination identity")
        val folder = scope.target
        val identity = DestinationIdentity(authority,root,folder)
        val resolver = context.contentResolver
        val uris = listOf(scope.root,scope.parent,scope.target).distinct().associateWith {
            DocumentsContract.buildDocumentUriUsingTree(tree,it)
        }
        val target = uris.getValue(folder)
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        fun checkScope() {
            cancellation.throwIfCanceled()
            if (!scope.permits(
                    treeGranted = { cancellation.throwIfCanceled(); granted(tree,read) },
                    documentGranted = { id -> cancellation.throwIfCanceled(); granted(uris.getValue(id),read) },
                    childOf = { parent,child ->
                        cancellation.throwIfCanceled()
                        DocumentsContract.isChildDocument(resolver,uris.getValue(parent),uris.getValue(child))
                    })) {
                throw SecurityException("Destination outside read scope")
            }
            cancellation.throwIfCanceled()
        }
        fun metadata(): CreationSupport {
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_FLAGS)
            val cursor = resolver.query(target, columns, null, null, null, cancellation)
                ?: throw IOException("Missing destination metadata")
            return cursor.use {
                if (!it.moveToFirst() || it.getString(it.getColumnIndexOrThrow(columns[0])) != folder ||
                    it.getString(it.getColumnIndexOrThrow(columns[1])) != DocumentsContract.Document.MIME_TYPE_DIR) {
                    throw IOException("Destination identity or type changed")
                }
                val flagIndex = it.getColumnIndex(columns[2])
                val flags = if (flagIndex < 0 || it.isNull(flagIndex)) null else it.getLong(flagIndex)
                if (it.moveToNext()) throw IOException("Ambiguous destination metadata")
                val extras = it.extras
                if (extras.getBoolean(DocumentsContract.EXTRA_LOADING, false) ||
                    extras.getString(DocumentsContract.EXTRA_ERROR) != null ||
                    extras.getString(DocumentsContract.EXTRA_INFO) != null) {
                    throw IOException("Incomplete destination metadata")
                }
                when {
                    flags == null || flags < 0 ||
                        (flags and DocumentsContract.Document.FLAG_VIRTUAL_DOCUMENT.toLong()) != 0L -> CreationSupport.UNKNOWN
                    (flags and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE.toLong()) != 0L -> CreationSupport.YES
                    else -> CreationSupport.NO
                }
            }
        }
        checkScope()
        val before = metadata()
        val listing = SafRootReader(context).list(tree, cancellation, folderId, parentId)
        if (listing !is DirectoryResult.Entries) throw IOException("Destination listing unavailable")
        checkScope()
        val after = metadata()
        checkScope()
        val support = if (before == after) after else CreationSupport.UNKNOWN
        val observation = DestinationObservation(identity,
            scope.grantsPresent({ granted(tree,read) },{ granted(uris.getValue(it),read) }),
            granted(tree,write) && granted(target,write),support,listing)
        cancellation.throwIfCanceled()
        // Generic creation support is not a trusted exact-name/no-replace contract.
        return DestinationPreflight.evaluate(identity, requestedName, bytes, observation, contract = null)
    }
}
