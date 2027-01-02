package com.decopa.filerion.storage

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.CancellationSignal
import android.os.Process
import android.provider.DocumentsContract
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryListing
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.TreeReadScope
import com.decopa.filerion.core.ScopedInputObservation
import com.decopa.filerion.core.ProviderCapabilityRegistry
import java.io.InputStream
import java.io.IOException

/** Transient scoped, read-only preview. Run on the existing bounded worker. */
internal class SafScopedReader(private val context: Context) {
    private fun hasRead(uri: Uri): Boolean =
        context.checkUriPermission(uri, Process.myPid(), Process.myUid(),
            Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Local recheck at an immediate stream/offer boundary. Containment is
     * still independently verified by withTarget before and after the action. */
    internal fun requireReadGrants(tree: Uri,parentId: String?,target: Uri,
                                  snapshot: DirectoryResult.Entries,cancellation: CancellationSignal) {
        readGrantCheck(tree,parentId,target,snapshot,cancellation)()
    }

    internal fun readGrantCheck(tree: Uri,parentId: String?,target: Uri,
                                snapshot: DirectoryResult.Entries,cancellation: CancellationSignal): () -> Unit {
        val root = DocumentsContract.getTreeDocumentId(tree)
        val scope = TreeReadScope.observedRow(tree.authority,root,
            DocumentsContract.getDocumentId(target),parentId,snapshot.treeIdentity)
            ?: throw IOException("Invalid observed scope")
        val documents = scope.documentIds.associateWith { DocumentsContract.buildDocumentUriUsingTree(tree,it) }
        return {
            cancellation.throwIfCanceled()
            if (!scope.grantsPresent({ hasRead(tree) },{ hasRead(documents.getValue(it)) }))
                throw SecurityException("Scoped read grant revoked")
            cancellation.throwIfCanceled()
        }
    }

    fun <T> read(tree: Uri, parentId: String?, entry: DirectoryEntry,
                 snapshot: DirectoryResult.Entries, cancellation: CancellationSignal,
                 consume: (() -> InputStream, () -> Boolean, Long?) -> T): T =
        withVerifiedTarget(tree, parentId, entry, snapshot, cancellation) { target, observed ->
            ScopedInputObservation.consume(readGrantCheck(tree,parentId,target,snapshot,cancellation),{
                val descriptor = context.contentResolver.openFileDescriptor(target, "r", cancellation)
                    ?: throw IOException("Missing preview stream")
                descriptor.observedInputStream()
            }) { open -> consume(open,{ cancellation.isCanceled },observed.sizeBytes) }
        }

    fun <T> withVerifiedTarget(tree: Uri, parentId: String?, entry: DirectoryEntry,
                               snapshot: DirectoryResult.Entries, cancellation: CancellationSignal,
                               action: (Uri, DirectoryEntry) -> T): T =
        withTarget(tree,parentId,entry,snapshot,cancellation,false,action)

    internal fun <T> withVirtualTarget(tree: Uri,parentId: String?,entry: DirectoryEntry,
                                       snapshot: DirectoryResult.Entries,cancellation: CancellationSignal,
                                       action: (Uri,DirectoryEntry) -> T): T =
        withTarget(tree,parentId,entry,snapshot,cancellation,true,action)

    private fun <T> withTarget(tree: Uri,parentId: String?,entry: DirectoryEntry,
                               snapshot: DirectoryResult.Entries,cancellation: CancellationSignal,
                               virtual: Boolean,action: (Uri,DirectoryEntry) -> T): T {
        fun representationAllowed(row: DirectoryEntry) =
            if (virtual) !row.isDirectory && row.virtualDocument == true else row.rawFileCandidate
        if (entry.mimeType == null) throw IOException("Missing MIME type")
        if (!representationAllowed(entry) || !DirectoryListing.containsUniqueRow(entry,snapshot) || tree.scheme != "content" ||
            !DocumentsContract.isTreeUri(tree)) throw IOException("Unsupported preview request")
        val authority = tree.authority?.takeIf { it.isNotBlank() }
            ?: throw IOException("Missing preview authority")
        val root = DocumentsContract.getTreeDocumentId(tree)
        if (tree != DocumentsContract.buildTreeDocumentUri(authority,root))
            throw IOException("Noncanonical preview tree")
        val scope = TreeReadScope.observedRow(authority,root,entry.documentId,parentId,snapshot.treeIdentity)
            ?: throw IOException("Preview listing belongs to a different or unknown tree scope")
        val resolver = context.contentResolver
        val uris = scope.documentIds.associateWith { DocumentsContract.buildDocumentUriUsingTree(tree,it) }
        val target = uris.getValue(scope.target)
        val capability = ProviderCapabilityRegistry.observe(entry,snapshot)
            ?: throw IOException("Missing scoped capability observation")
        val operation = if (virtual) ProviderCapabilityRegistry.Operation.TYPED_EXPORT
            else ProviderCapabilityRegistry.Operation.RAW_READ
        fun checkReadGrants() {
            cancellation.throwIfCanceled()
            if (!scope.grantsPresent({ hasRead(tree) },{ hasRead(uris.getValue(it)) }))
                throw SecurityException("Preview grant revoked")
        }
        fun checkScope() {
            if (!scope.permits(
                    treeGranted = { cancellation.throwIfCanceled(); hasRead(tree) },
                    documentGranted = { document -> cancellation.throwIfCanceled(); hasRead(uris.getValue(document)) },
                    childOf = { ancestor,child ->
                        cancellation.throwIfCanceled()
                        DocumentsContract.isChildDocument(resolver,uris.getValue(ancestor),uris.getValue(child))
                    }
                )) throw SecurityException("Preview outside granted scope")
            cancellation.throwIfCanceled()
        }
        fun checkMetadata(): DirectoryEntry {
            checkReadGrants()
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_FLAGS)
            val cursor = resolver.query(target, columns, null, null, null, cancellation)
                ?: throw IOException("Missing preview metadata")
            val actual = cursor.use {
                it.providerQueryState().requireReady()
                if (!it.moveToFirst()) throw IOException("Preview metadata changed or incomplete")
                fun optionalLong(column: String): Long? {
                    return it.strictProviderInteger(it.getColumnIndex(column))?.takeIf { value -> value >= 0 }
                }
                val observed = DirectoryEntry(
                    it.strictProviderText(it.getColumnIndexOrThrow(columns[0])) ?: throw IOException("Missing identity"),
                    it.strictProviderText(it.getColumnIndexOrThrow(columns[1])) ?: throw IOException("Missing name"),
                    it.strictProviderText(it.getColumnIndexOrThrow(columns[2])),
                    optionalLong(columns[3]), optionalLong(columns[4]),it.observedVirtualDocument())
                if (!representationAllowed(observed) || !entry.matchesKnownMetadata(observed) || it.moveToNext())
                    throw IOException("Preview metadata changed or incomplete")
                it.providerQueryState().requireReady()
                observed
            }
            cancellation.throwIfCanceled()
            return actual
        }
        checkScope()
        if (capability.assess(operation,snapshot,true).state != ProviderCapabilityRegistry.State.CONDITIONAL)
            throw IOException("Representation not admitted by adapter policy")
        val before = checkMetadata()
        checkScope()
        val preview = action(target, before)
        // Do not knowingly query provider metadata after a revoked grant.
        // The full containment check below remains necessary after metadata.
        if (checkMetadata() != before) throw IOException("Metadata changed during scoped read")
        checkScope()
        return preview
    }
}
