package com.decopa.filerion.storage

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.CancellationSignal
import android.os.Process
import android.provider.DocumentsContract
import com.decopa.filerion.core.ExportPolicy
import com.decopa.filerion.core.ProfileRecoveryWorkspace
import com.decopa.filerion.core.PrivateStageReceipt
import com.decopa.filerion.core.WorkspaceAccessBroker
import java.io.FilterInputStream
import java.io.IOException
import java.util.UUID

/** One explicitly selected raw document, no tree or persisted permission,
 * no stable provider-version claim and no source mutation. */
internal class SafProfileDocument(private val context: Context) {
    private data class Observation(val id: String,val mime: String,val bytes: Long,val modified: Long?)
    fun stage(owner: ProfileRecoveryWorkspace,session: WorkspaceAccessBroker.Session,uri: Uri,
              signal: CancellationSignal,stopped: () -> Boolean): PrivateStageReceipt {
        val authority = uri.authority?.takeIf { it.isNotBlank() } ?: throw IOException("Missing authority")
        if (uri.scheme != "content" || !DocumentsContract.isDocumentUri(context,uri) ||
            DocumentsContract.isTreeUri(uri)) throw IOException("Unsupported document")
        val id = DocumentsContract.getDocumentId(uri)
        if (uri != DocumentsContract.buildDocumentUri(authority,id)) throw IOException("Noncanonical document")
        fun live(): Boolean = !stopped() && !signal.isCanceled &&
            owner.permitsSession(session) && context.checkUriPermission(uri,Process.myPid(),Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
        fun requireLive() { if (!live()) throw SecurityException("Read scope unavailable") }
        fun observe(): Observation {
            requireLive()
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,DocumentsContract.Document.COLUMN_FLAGS)
            val cursor = context.contentResolver.query(uri,columns,null,null,null,signal)
                ?: throw IOException("Missing document metadata")
            return cursor.use {
                it.providerQueryState().requireReady()
                if (!it.moveToFirst()) throw IOException("Missing document")
                val actualId = it.strictProviderText(it.getColumnIndexOrThrow(columns[0]))
                val mime = it.strictProviderText(it.getColumnIndexOrThrow(columns[1]))
                val bytes = it.strictProviderInteger(it.getColumnIndexOrThrow(columns[2]))
                val modified = it.strictProviderInteger(it.getColumnIndex(columns[3]))
                if (actualId != id || mime == null || !ExportPolicy.validMime(mime) ||
                    bytes == null || bytes !in 0L..ExportPolicy.MAX_BYTES ||
                    it.observedVirtualDocument() != false || it.moveToNext())
                    throw IOException("Unsupported document metadata")
                it.providerQueryState().requireReady()
                requireLive()
                Observation(id,mime,bytes,modified)
            }
        }
        if (!owner.permitsDelivery(session)) throw SecurityException("Profile unavailable")
        val before = observe()
        if (!owner.permitsDelivery(session)) throw SecurityException("Profile unavailable")
        // The exact single-document scope is its own root, not a tree grant.
        val scope = WorkspaceAccessBroker.Scope(authority,id,id,"raw:"+before.mime,null,
            WorkspaceAccessBroker.Operation.READ)
        val grant = owner.admitRead(session,scope,::live) ?: throw SecurityException("Read admission unavailable")
        try {
            return owner.stage(session,grant,scope,UUID.randomUUID(),before.bytes,::live,{
                requireLive()
                val descriptor = context.contentResolver.openAssetFileDescriptor(uri,"r",signal)
                    ?: throw IOException("Missing stream")
                val stream = descriptor.observedInputStream(before.bytes,stopped)
                object : FilterInputStream(stream) {
                    private var closed = false
                    override fun close() {
                        if (closed) return
                        closed = true
                        super.close()
                        requireLive()
                        if (observe() != before) throw IOException("Observed document changed")
                    }
                }
            },stopped)
        } finally {
            owner.revoke(grant)
        }
    }
}
