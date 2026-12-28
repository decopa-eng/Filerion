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
            return stager.stageScopedExpectedEvidence(id,SplitManifestPreview.PART_BYTES,
                StagedCopyEvidence(part.bytes,part.sha256),{ cancellation.isCanceled }) { consume ->
                scoped.read(tree,parentId,entry,snapshot,cancellation) { open,stopped,size ->
                    SplitManifestPreview.captureObserved(entry,snapshot,size,manifest,index,payload,open,stopped)
                    consume({ ByteArrayInputStream(payload) },stopped)
                }
            }
        } finally { payload.fill(0) }
    }

    fun read(tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): SplitMerge.Manifest =
        scoped.read(tree,parentId,entry,snapshot,cancellation) { open,cancelled,observedSize ->
            SplitManifestPreview.readObserved(entry,snapshot,observedSize,open,cancelled)
        }
}
