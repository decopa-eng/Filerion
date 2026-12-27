package com.decopa.filerion.storage

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.DocumentsContract
import com.decopa.filerion.core.DestinationNamePolicy
import com.decopa.filerion.core.NewDocumentTarget
import com.decopa.filerion.core.NewDocumentReceipt
import com.decopa.filerion.core.PrivateCopyStager
import com.decopa.filerion.core.PrivateStageReceipt
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * Adapter ONLY for the successful result of our own ACTION_CREATE_DOCUMENT request.
 * The caller must bind the result to its live, one-shot picker session; never pass
 * arbitrary intents or previously selected URIs. No persisted grants or deletes.
 */
internal class SafNewDocumentExporter(private val context: Context, private val stager: PrivateCopyStager) {
    fun createIntent(name: String, mime: String): Intent {
        require(DestinationNamePolicy.rejection(name) == null)
        require(validMime(mime))
        return Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mime
            putExtra(Intent.EXTRA_TITLE, name)
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        }
    }

    fun exportCreated(receipt: PrivateStageReceipt, result: Intent, sourceAuthority: String,
                      sourceId: String, mime: String, cancellation: CancellationSignal): NewDocumentReceipt {
        require(validMime(mime))
        require(sourceAuthority.isNotBlank() && sourceId.isNotBlank())
        val uri = result.data ?: throw IOException("Missing created document")
        val authority = uri.authority ?: throw IOException("Missing document authority")
        if (uri.scheme != "content" || DocumentsContract.isTreeUri(uri) ||
            !DocumentsContract.isDocumentUri(context, uri)) throw IOException("Invalid created document URI")
        val id = DocumentsContract.getDocumentId(uri)
        if (id.isBlank() || id.length > 4096 || uri != DocumentsContract.buildDocumentUri(authority, id) ||
            (authority == sourceAuthority && id == sourceId)) throw IOException("Invalid or aliased target")
        val needed = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        if ((result.flags and needed) != needed) throw SecurityException("Missing picker grants")
        val resolver = context.contentResolver
        fun checkGrants() {
            cancellation.throwIfCanceled()
            if (context.checkUriPermission(uri, Process.myPid(), Process.myUid(), needed) !=
                PackageManager.PERMISSION_GRANTED) throw SecurityException("Export grant revoked")
        }
        fun metadata(expectedSize: Long) {
            checkGrants()
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE)
            val cursor = resolver.query(uri, columns, null, null, null, cancellation)
                ?: throw IOException("Missing created document metadata")
            cursor.use {
                val extras = it.extras
                if (extras.getBoolean(DocumentsContract.EXTRA_LOADING, false) ||
                    extras.getString(DocumentsContract.EXTRA_ERROR) != null ||
                    extras.getString(DocumentsContract.EXTRA_INFO) != null ||
                    !it.moveToFirst() || it.getString(it.getColumnIndexOrThrow(columns[0])) != id ||
                    it.getString(it.getColumnIndexOrThrow(columns[1])) != mime) {
                    throw IOException("Created document identity or type changed")
                }
                val sizeIndex = it.getColumnIndex(columns[2])
                if (sizeIndex >= 0 && !it.isNull(sizeIndex) && it.getLong(sizeIndex) != expectedSize) {
                    throw IOException("Created document size mismatch")
                }
                if (it.moveToNext()) throw IOException("Ambiguous created document")
            }
            checkGrants()
        }
        val targetHash = MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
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
                val fd = resolver.openFileDescriptor(uri, "w", cancellation)
                    ?: throw IOException("Missing export output")
                return ParcelFileDescriptor.AutoCloseOutputStream(fd)
            }
            override fun openRead(): InputStream {
                checkGrants()
                val fd = resolver.openFileDescriptor(uri, "r", cancellation)
                    ?: throw IOException("Missing export input")
                return ParcelFileDescriptor.AutoCloseInputStream(fd)
            }
            override fun checkAfter(expectedBytes: Long) = metadata(expectedBytes)
        }
        return stager.exportNewDocument(receipt, target) { cancellation.isCanceled }
    }

    private fun validMime(mime: String): Boolean =
        mime.length in 3..256 && mime.matches(Regex("[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+-]+")) &&
            mime != DocumentsContract.Document.MIME_TYPE_DIR
}
