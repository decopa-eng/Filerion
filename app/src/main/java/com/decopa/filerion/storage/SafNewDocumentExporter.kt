package com.decopa.filerion.storage

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.DocumentsContract
import com.decopa.filerion.core.CreatedDocumentName
import com.decopa.filerion.core.DestinationNamePolicy
import com.decopa.filerion.core.ExportPolicy
import com.decopa.filerion.core.NewDocumentTarget
import com.decopa.filerion.core.NewDocumentReceipt
import com.decopa.filerion.core.PrivateCopyStager
import com.decopa.filerion.core.PrivateStageReceipt
import com.decopa.filerion.core.TransferProgress
import com.decopa.filerion.core.StagedCopy
import com.decopa.filerion.core.SinglePickerResult
import com.decopa.filerion.core.closeWithReportedErrorCheck
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import com.decopa.filerion.core.MergeSourceExclusion

/**
 * Adapter ONLY for the successful result of our own ACTION_CREATE_DOCUMENT request.
 * The caller must bind the result to its live, one-shot picker session; never pass
 * arbitrary intents or previously selected URIs. No persisted grants or deletes.
 */
internal class SafNewDocumentExporter(private val context: Context, private val stager: PrivateCopyStager) {
    /** Best-effort initial picker location, based on a previously observed read tree.
     * Does not grant or imply write access. Called only on the existing worker. */
    fun initialDirectory(tree: Uri, folderId: String?, cancellation: CancellationSignal): Uri? {
        cancellation.throwIfCanceled()
        return try {
            val authority = tree.authority ?: return null
            if (tree.scheme != "content" || !DocumentsContract.isTreeUri(tree)) return null
            val root = DocumentsContract.getTreeDocumentId(tree)
            if (root.isBlank() || root.length > 4096 ||
                tree != DocumentsContract.buildTreeDocumentUri(authority, root)) return null
            val id = folderId ?: root
            if (id.isBlank() || id.length > 4096) return null
            val directory = DocumentsContract.buildDocumentUriUsingTree(tree, id)
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(tree, root)
            fun readable(uri: Uri) = context.checkUriPermission(uri, Process.myPid(), Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
            if (!readable(tree) || !readable(directory)) return null
            if (id != root && !DocumentsContract.isChildDocument(context.contentResolver, rootUri, directory))
                return null
            cancellation.throwIfCanceled()
            if (!readable(tree) || !readable(directory)) return null
            directory
        } catch (_: RuntimeException) {
            cancellation.throwIfCanceled()
            null
        }
    }

    fun createIntent(name: String, mime: String, initialDirectory: Uri? = null): Intent {
        require(DestinationNamePolicy.rejection(name) == null)
        require(ExportPolicy.validMime(mime))
        return Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mime
            putExtra(Intent.EXTRA_TITLE, name)
            initialDirectory?.let { putExtra(DocumentsContract.EXTRA_INITIAL_URI, it) }
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        }
    }

    fun exportCreated(receipt: PrivateStageReceipt, result: Intent, sourceAuthority: String,
                      sourceId: String, mime: String, cancellation: CancellationSignal,
                      sourceGranted: () -> Boolean,
                      progress: (TransferProgress) -> Unit = {},
                      excludedTargets: Set<String> = emptySet()): NewDocumentReceipt {
        require(sourceAuthority.isNotBlank() && sourceId.isNotBlank())
        require(excludedTargets.size <= 2 * com.decopa.filerion.core.BatchStagePlan.MAX_ITEMS &&
            excludedTargets.all { MergeSourceExclusion.validFingerprint(it) })
        return exportCreatedInternal(receipt,result,sourceAuthority,sourceId,mime,cancellation,progress,
            cancelled={ !sourceGranted() },excludedTargets=excludedTargets)
    }

    /** A verified app-private source has no external provider identity. Still
     * requires the one-shot successful CREATE_DOCUMENT result and empty target.
     * Never accepts an arbitrary pre-existing document or a remote filename. */
    fun exportPrivateCreated(receipt: PrivateStageReceipt, result: Intent, mime: String,
                             cancellation: CancellationSignal,
                             progress: (TransferProgress) -> Unit = {}): NewDocumentReceipt =
        exportCreatedInternal(receipt,result,null,null,mime,cancellation,progress)

    /** A foreground owner may stop independently of asynchronous Android
     * CancellationSignal delivery. Check both at the existing SafeCore and
     * provider boundaries; the callback must be nonblocking/thread-safe. */
    fun exportPrivateCreatedWithCancellation(receipt: PrivateStageReceipt, result: Intent, mime: String,
                                             cancellation: CancellationSignal, cancelled: () -> Boolean,
                                             progress: (TransferProgress) -> Unit = {}): NewDocumentReceipt =
        exportCreatedInternal(receipt,result,null,null,mime,cancellation,progress,cancelled)

    fun exportMergedCreated(receipt: PrivateStageReceipt, result: Intent, sources: MergeSourceExclusion,
                            mime: String, cancellation: CancellationSignal,
                            sourceGranted: () -> Boolean, progress: (TransferProgress) -> Unit = {}): NewDocumentReceipt =
        exportCreatedInternal(receipt,result,null,null,mime,cancellation,progress,
            cancelled={ !sourceGranted() },mergeSources=sources)

    private fun exportCreatedInternal(receipt: PrivateStageReceipt, result: Intent,
                      sourceAuthority: String?, sourceId: String?, mime: String,
                      cancellation: CancellationSignal,
                      progress: (TransferProgress) -> Unit,
                      cancelled: () -> Boolean = { false },
                      mergeSources: MergeSourceExclusion? = null,
                      excludedTargets: Set<String> = emptySet()): NewDocumentReceipt {
        fun stopped() = cancelled() || cancellation.isCanceled || Thread.currentThread().isInterrupted
        fun checkCancellation() {
            if (stopped()) throw StagedCopy.Cancelled()
        }
        checkCancellation()
        require(ExportPolicy.validMime(mime))
        require((sourceAuthority == null) == (sourceId == null))
        val clip = result.clipData
        val uri = SinglePickerResult.resolve(result.data,clip?.itemCount) { clip?.getItemAt(0)?.uri }
            ?: throw IOException("Missing or ambiguous created document")
        val authority = uri.authority ?: throw IOException("Missing document authority")
        if (uri.scheme != "content" || DocumentsContract.isTreeUri(uri) ||
            !DocumentsContract.isDocumentUri(context, uri)) throw IOException("Invalid created document URI")
        val id = DocumentsContract.getDocumentId(uri)
        if (id.isBlank() || id.length > 4096 || uri != DocumentsContract.buildDocumentUri(authority, id) ||
            (authority == sourceAuthority && id == sourceId)) throw IOException("Invalid or aliased target")
        val needed = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        if ((result.flags and needed) != needed) throw SecurityException("Missing picker grants")
        val resolver = context.contentResolver
        val access = com.decopa.filerion.core.PublicationAccess {
            context.checkUriPermission(uri,Process.myPid(),Process.myUid(),needed) ==
                PackageManager.PERMISSION_GRANTED
        }
        fun checkGrants() {
            checkCancellation()
            access.requireCurrent()
            checkCancellation()
        }
        // StagedCopy checks cancellation around each read/write iteration,
        // and again before journal confirmation. Latch observed target
        // denial there too, not only at descriptor and metadata boundaries.
        fun stopOrCheckTarget(): Boolean {
            if (stopped()) return true
            access.requireCurrent()
            return stopped()
        }
        val targetName = CreatedDocumentName()
        fun metadata(expectedSize: Long) {
            checkGrants()
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_FLAGS, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val cursor = resolver.query(uri, columns, null, null, null, cancellation)
                ?: throw IOException("Missing created document metadata")
            cursor.use {
                it.providerQueryState().requireReady()
                if (!it.moveToFirst() || it.strictProviderText(it.getColumnIndexOrThrow(columns[0])) != id ||
                    it.strictProviderText(it.getColumnIndexOrThrow(columns[1])) != mime) {
                    throw IOException("Created document identity or type changed")
                }
                targetName.requireCurrent(it.strictProviderText(it.getColumnIndex(columns[4])))
                val observedSize = it.strictProviderInteger(it.getColumnIndex(columns[2]))
                if (observedSize != null && observedSize != expectedSize) {
                    throw IOException("Created document size mismatch")
                }
                if (it.observedVirtualDocument() == true) throw IOException("Virtual export target")
                if (it.moveToNext()) throw IOException("Ambiguous created document")
                it.providerQueryState().requireReady()
            }
            checkGrants()
        }
        val targetHash = MergeSourceExclusion.fingerprint(uri.toString())
        if (mergeSources?.excludes(targetHash) == true || targetHash in excludedTargets)
            throw IOException("Target aliases a protected source or earlier destination")
        val target = object : NewDocumentTarget {
            override val fingerprint = targetHash
            override fun checkEmpty() {
                metadata(0)
                openRead().use { if (it.read() != -1) throw IOException("Target is not empty") }
                metadata(0)
            }
            override fun openOutput(): OutputStream {
                // Recheck emptiness immediately before opening. Provider isolation is
                // not guaranteed; only a newly created document is eligible.
                checkEmpty()
                checkGrants()
                val fd = resolver.openFileDescriptor(uri, "w", cancellation)
                    ?: throw IOException("Missing export output")
                // AOSP AutoCloseOutputStream closes but does not explicitly check
                // already reported peer errors. Check before closing the descriptor;
                // absence of an error is NOT acknowledgement or durability.
                return object : ParcelFileDescriptor.AutoCloseOutputStream(fd) {
                    private var finished = false
                    override fun close() {
                        if (finished) return
                        finished = true
                        closeWithReportedErrorCheck(
                            { if (fd.canDetectErrors()) fd.checkError() },
                            { super.close() }
                        )
                    }
                }
            }
            override fun openRead(): InputStream {
                checkGrants()
                val fd = resolver.openFileDescriptor(uri, "r", cancellation)
                    ?: throw IOException("Missing export input")
                return fd.observedInputStream()
            }
            override fun checkAfter(expectedBytes: Long) = metadata(expectedBytes)
        }
        return if (mergeSources == null) stager.exportNewDocumentObserved(receipt,target,progress,::stopOrCheckTarget)
            else stager.exportMergedDocument(receipt,target,mergeSources,progress,::stopOrCheckTarget)
    }

}
