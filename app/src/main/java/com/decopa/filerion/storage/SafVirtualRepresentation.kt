package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import android.provider.DocumentsContract
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.ExportPolicy
import com.decopa.filerion.core.MergeSourceExclusion
import com.decopa.filerion.core.PrivateCopyStager
import com.decopa.filerion.core.PrivateStageReceipt
import com.decopa.filerion.core.TransferProgress
import com.decopa.filerion.core.VirtualRepresentation
import com.decopa.filerion.core.ScopedInputObservation
import java.io.IOException
import java.util.UUID

/** Explicit provider-supplied typed bytes; never use the virtual document's
 * logical size as the representation length. No raw-stream fallback. */
internal class SafVirtualRepresentation(private val context: Context) {
    private val scoped = SafScopedReader(context)
    fun offers(tree: Uri,parentId: String?,entry: DirectoryEntry,snapshot: DirectoryResult.Entries,
               cancellation: CancellationSignal): List<String> =
        scoped.withVirtualTarget(tree,parentId,entry,snapshot,cancellation) { target,_ ->
            scoped.requireReadGrants(tree,parentId,target,snapshot,cancellation)
            VirtualRepresentation.offered(context.contentResolver.getStreamTypes(target,"*/*")).also {
                scoped.requireReadGrants(tree,parentId,target,snapshot,cancellation)
            }
        }

    fun stage(stager: PrivateCopyStager,tree: Uri,parentId: String?,entry: DirectoryEntry,
              snapshot: DirectoryResult.Entries,mime: String,cancellation: CancellationSignal,
              progress: (TransferProgress) -> Unit): Pair<PrivateStageReceipt,MergeSourceExclusion> {
        VirtualRepresentation.name(mime)
        val authority = tree.authority ?: throw IOException("Missing source authority")
        val source = DocumentsContract.buildDocumentUri(authority,entry.documentId)
        val exclusion = MergeSourceExclusion.forVirtualSource(MergeSourceExclusion.fingerprint(source.toString()))
        val receipt = stager.stageVirtualRepresentation(UUID.randomUUID(),exclusion,
            { cancellation.isCanceled },progress) { consume ->
            scoped.withVirtualTarget(tree,parentId,entry,snapshot,cancellation) { target,_ ->
                fun checkOffer() {
                    scoped.requireReadGrants(tree,parentId,target,snapshot,cancellation)
                    VirtualRepresentation.requireOffered(mime,context.contentResolver.getStreamTypes(target,"*/*"))
                    scoped.requireReadGrants(tree,parentId,target,snapshot,cancellation)
                }
                checkOffer()
                ScopedInputObservation.consume(scoped.readGrantCheck(tree,parentId,target,snapshot,cancellation),{
                    val fd = context.contentResolver.openTypedAssetFileDescriptor(target,mime,null,cancellation)
                        ?: throw IOException("Missing typed representation")
                    fd.observedInputStream(ExportPolicy.MAX_BYTES) { cancellation.isCanceled }
                }) { open -> consume(open,{ cancellation.isCanceled },null) }
                checkOffer()
            }
        }
        return receipt to exclusion
    }
}
