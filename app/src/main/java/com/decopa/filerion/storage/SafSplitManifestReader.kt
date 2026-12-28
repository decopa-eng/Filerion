package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.SplitManifestPreview
import com.decopa.filerion.core.SplitMerge
import com.decopa.filerion.core.PrivateCopyStager
import com.decopa.filerion.core.PrivateStageReceipt
import com.decopa.filerion.core.StagedCopyEvidence
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.UUID

internal class SafSplitManifestReader(context: Context) {
    private val scoped = SafScopedReader(context)

    /** Journal/quota, private readback and scope post-check precede picker. */
    fun stagePart(tree: Uri, parentId: String?, entry: DirectoryEntry,
                  snapshot: DirectoryResult.Entries, cancellation: CancellationSignal,
                  manifest: SplitMerge.Manifest, index: Int,
                  stager: PrivateCopyStager, id: UUID): PrivateStageReceipt {
        val part = SplitManifestPreview.selectedPart(entry,snapshot,manifest,index)
        val payload = ByteArray(part.bytes.toInt())
        try {
            val receipt = stager.stageScoped(id,SplitManifestPreview.PART_BYTES,part.bytes,
                { cancellation.isCanceled }) { consume ->
                scoped.read(tree,parentId,entry,snapshot,cancellation) { open,stopped,size ->
                    SplitManifestPreview.captureObserved(entry,snapshot,size,manifest,index,payload,open,stopped)
                    consume({ ByteArrayInputStream(payload) },stopped)
                }
            }
            if (receipt.evidence != StagedCopyEvidence(part.bytes,part.sha256))
                throw IOException("Selected stage evidence mismatch")
            return receipt
        } finally { payload.fill(0) }
    }

    fun read(tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): SplitMerge.Manifest =
        scoped.read(tree,parentId,entry,snapshot,cancellation) { open,cancelled,observedSize ->
            SplitManifestPreview.readObserved(entry,snapshot,observedSize,open,cancelled)
        }
}
