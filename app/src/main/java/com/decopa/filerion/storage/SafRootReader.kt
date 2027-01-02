package com.decopa.filerion.storage

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.CancellationSignal
import android.os.OperationCanceledException
import android.os.Process
import android.provider.DocumentsContract
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryListing
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.ListingFailure
import com.decopa.filerion.core.TreeReadScope
import java.io.FileNotFoundException

/**
 * Read-only directory listing inside a tree URI returned by the system picker.
 * No persistence of grants, recursive traversal, mutation, path guessing or broad permissions.
 * Call off the main thread. Provider data and Android URI grants remain authoritative.
 */
class SafRootReader(private val context: Context) {
    private val columns = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        DocumentsContract.Document.COLUMN_FLAGS
    )

    private fun hasRead(uri: Uri): Boolean =
        context.checkUriPermission(uri, Process.myPid(), Process.myUid(),
            Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun list(tree: Uri, cancellation: CancellationSignal = CancellationSignal(),
             documentId: String? = null, parentId: String? = null): DirectoryResult {
        fun failure(reason: ListingFailure) = DirectoryResult.Failure(reason)
        try {
            if (tree.scheme != "content" || !DocumentsContract.isTreeUri(tree)) {
                return failure(ListingFailure.INVALID_PROVIDER_DATA)
            }
            if (cancellation.isCanceled) return failure(ListingFailure.CANCELLED)
            if (!hasRead(tree)) return failure(ListingFailure.DENIED)
            val authority = tree.authority?.takeIf { it.isNotBlank() }
                ?: return failure(ListingFailure.INVALID_PROVIDER_DATA)
            val root = DocumentsContract.getTreeDocumentId(tree)
            val scope = TreeReadScope.resolve(root,documentId,parentId)
                ?: return failure(ListingFailure.INVALID_PROVIDER_DATA)
            if (tree != DocumentsContract.buildTreeDocumentUri(authority,root))
                return failure(ListingFailure.INVALID_PROVIDER_DATA)
            val target = scope.target
            val resolver = context.contentResolver
            val uris = listOf(scope.root,scope.target,scope.parent).distinct().associateWith {
                DocumentsContract.buildDocumentUriUsingTree(tree,it)
            }
            fun withinScope(): Boolean = scope.permits(
                treeGranted = { cancellation.throwIfCanceled(); hasRead(tree) },
                documentGranted = { id -> cancellation.throwIfCanceled(); hasRead(uris.getValue(id)) },
                childOf = { parent,child ->
                    cancellation.throwIfCanceled()
                    DocumentsContract.isChildDocument(resolver,uris.getValue(parent),uris.getValue(child))
                }
            )
            if (!withinScope()) return failure(ListingFailure.DENIED)
            if (cancellation.isCanceled) return failure(ListingFailure.CANCELLED)
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, target)
            val cursor = context.contentResolver.query(children, columns, null, null, null, cancellation)
                ?: return failure(ListingFailure.UNAVAILABLE)
            val result = cursor.use { c ->
                val id = c.getColumnIndexOrThrow(columns[0])
                val name = c.getColumnIndexOrThrow(columns[1])
                val mime = c.getColumnIndex(columns[2])
                val size = c.getColumnIndex(columns[3])
                val modified = c.getColumnIndex(columns[4])
                val rows = sequence {
                    while (!cancellation.isCanceled && c.moveToNext()) {
                        val itemId = c.getString(id) ?: throw IllegalArgumentException("Missing identity")
                        val label = c.getString(name) ?: throw IllegalArgumentException("Missing display name")
                        if (itemId == root || itemId == target || itemId == parentId) throw IllegalArgumentException("Ancestor returned as child")
                        val flags = c.observedDocumentFlags()
                        yield(DirectoryEntry(itemId, label,
                            if (mime < 0 || c.isNull(mime)) null else c.getString(mime),
                            if (size < 0 || c.isNull(size)) null else c.getLong(size).takeIf { it >= 0 },
                            if (modified < 0 || c.isNull(modified)) null else c.getLong(modified).takeIf { it >= 0 },
                            flags.virtualDocumentFlag(),flags.providerFlagHints()))
                    }
                }
                val listing = DirectoryListing.collect(rows, cancelled = { cancellation.isCanceled })
                if (listing is DirectoryResult.Failure) return@use listing
                val extras = c.extras
                if (extras.getString(DocumentsContract.EXTRA_ERROR) != null) {
                    return@use failure(ListingFailure.UNAVAILABLE)
                }
                if (listing is DirectoryResult.Entries &&
                    (extras.getBoolean(DocumentsContract.EXTRA_LOADING, false) ||
                        extras.getString(DocumentsContract.EXTRA_INFO) != null)) {
                    return@use listing.copy(complete = false)
                }
                listing
            }
            if (cancellation.isCanceled) return failure(ListingFailure.CANCELLED)
            if (!withinScope()) return failure(ListingFailure.DENIED)
            if (cancellation.isCanceled) return failure(ListingFailure.CANCELLED)
            return result
        } catch (_: OperationCanceledException) {
            return failure(ListingFailure.CANCELLED)
        } catch (_: SecurityException) {
            return failure(ListingFailure.DENIED)
        } catch (_: IllegalArgumentException) {
            return failure(ListingFailure.INVALID_PROVIDER_DATA)
        } catch (_: FileNotFoundException) {
            return failure(ListingFailure.UNAVAILABLE)
        } catch (_: RuntimeException) {
            return failure(ListingFailure.UNAVAILABLE)
        }
    }
}
