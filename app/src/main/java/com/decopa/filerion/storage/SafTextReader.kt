package com.decopa.filerion.storage

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.DocumentsContract
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.PlainTextPreview
import com.decopa.filerion.core.TextPreview
import java.io.IOException

/** Transient scoped, read-only preview. Run on the existing bounded worker. */
class SafTextReader(private val context: Context) {
    private fun hasRead(uri: Uri): Boolean =
        context.checkUriPermission(uri, Process.myPid(), Process.myUid(),
            Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun read(tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): TextPreview {
        if (!PlainTextPreview.eligible(entry, snapshot) || tree.scheme != "content" ||
            !DocumentsContract.isTreeUri(tree)) throw IOException("Unsupported preview request")
        val root = DocumentsContract.getTreeDocumentId(tree)
        val parent = parentId ?: root
        val id = entry.documentId
        if (root.isBlank() || root.length > 4096 || parent.isBlank() || parent.length > 4096 ||
            id == root || id == parent) throw IOException("Invalid preview identity")
        val resolver = context.contentResolver
        val rootUri = DocumentsContract.buildDocumentUriUsingTree(tree, root)
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(tree, parent)
        val target = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        fun checkScope() {
            cancellation.throwIfCanceled()
            if (!hasRead(tree) || !hasRead(parentUri) || !hasRead(target) ||
                (parent != root && !DocumentsContract.isChildDocument(resolver, rootUri, parentUri)) ||
                !DocumentsContract.isChildDocument(resolver, rootUri, target) ||
                (parent != root && !DocumentsContract.isChildDocument(resolver, parentUri, target))) {
                throw SecurityException("Preview outside granted scope")
            }
            cancellation.throwIfCanceled()
        }
        fun checkMetadata() {
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_MIME_TYPE)
            val cursor = resolver.query(target, columns, null, null, null, cancellation)
                ?: throw IOException("Missing preview metadata")
            cursor.use {
                val extras = it.extras
                if (extras.getBoolean(DocumentsContract.EXTRA_LOADING, false) ||
                    extras.getString(DocumentsContract.EXTRA_ERROR) != null ||
                    extras.getString(DocumentsContract.EXTRA_INFO) != null ||
                    !it.moveToFirst() || it.getString(it.getColumnIndexOrThrow(columns[0])) != id ||
                    it.getString(it.getColumnIndexOrThrow(columns[1])) != "text/plain" ||
                    it.moveToNext()) throw IOException("Preview metadata changed or incomplete")
            }
            cancellation.throwIfCanceled()
        }
        checkScope()
        checkMetadata()
        checkScope()
        val preview = PlainTextPreview.read({
            val descriptor = resolver.openFileDescriptor(target, "r", cancellation)
                ?: throw IOException("Missing preview stream")
            ParcelFileDescriptor.AutoCloseInputStream(descriptor)
        }, cancelled = { cancellation.isCanceled })
        checkMetadata()
        checkScope()
        return preview
    }
}
