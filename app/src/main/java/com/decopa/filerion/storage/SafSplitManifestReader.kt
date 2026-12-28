package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.SplitManifestPreview
import com.decopa.filerion.core.SplitManifestExport
import com.decopa.filerion.core.SplitManifestImport
import com.decopa.filerion.core.SplitMerge
import com.decopa.filerion.core.PrivateCopyStager
import com.decopa.filerion.core.PrivateStageReceipt
import com.decopa.filerion.core.StagedCopyEvidence
import com.decopa.filerion.core.MergeSourceExclusion
import com.decopa.filerion.core.TransferProgress
import android.provider.DocumentsContract
import java.io.IOException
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

    /** Only the reviewed canonical manifest is staged; the source is
     * independently reread before consuming it, under the same scope guard. */
    fun stageManifest(tree: Uri, parentId: String?, entry: DirectoryEntry,
                      snapshot: DirectoryResult.Entries, cancellation: CancellationSignal,
                      payload: SplitManifestExport, stager: PrivateCopyStager,
                      id: UUID): PrivateStageReceipt =
        stager.stageScopedExpectedEvidence(id,SplitMerge.MAX_MANIFEST_CHARS.toLong(),
            payload.evidence,{ cancellation.isCanceled }) { consume ->
            scoped.read(tree,parentId,entry,snapshot,cancellation) { open,stopped,size ->
                val current = SplitManifestPreview.readObserved(entry,snapshot,size,open,stopped)
                payload.requireUnchanged(current)
                consume(payload::open,stopped)
            }
        }

    /** Compare one explicitly selected file to a previously reviewed claim.
     * Only the candidate stream is opened; the displayed manifest is historical. */
    fun verifyImportedPart(tree: Uri, parentId: String?, manifestEntry: DirectoryEntry,
                           entry: DirectoryEntry, snapshot: DirectoryResult.Entries,
                           cancellation: CancellationSignal, manifest: SplitMerge.Manifest,
                           index: Int): Boolean =
        scoped.read(tree,parentId,entry,snapshot,cancellation) { open,stopped,size ->
            SplitManifestImport.verifyPartObserved(manifestEntry,entry,snapshot,size,manifest,index,open,stopped)
        }

    /** Verify the whole ordered byte observation using one scoped stream per row. */
    fun verifyImportedSet(tree: Uri, parentId: String?, manifestEntry: DirectoryEntry,
                          entries: List<DirectoryEntry>, snapshot: DirectoryResult.Entries,
                          cancellation: CancellationSignal, manifest: SplitMerge.Manifest): Boolean =
        SplitManifestImport.verifySetObserved(manifestEntry,entries,snapshot,manifest,{ entry, consume ->
            scoped.read(tree,parentId,entry,snapshot,cancellation) { open,stopped,size ->
                consume(size,open,stopped)
            }
        },{ cancellation.isCanceled })

    /** Use canonical non-tree document URIs, as used by the target adapter. */
    fun mergeSources(tree: Uri, manifestEntry: DirectoryEntry,
                     entries: List<DirectoryEntry>): MergeSourceExclusion {
        val authority = tree.authority ?: throw IOException("Missing source authority")
        if (tree.scheme != "content" || !DocumentsContract.isTreeUri(tree))
            throw IOException("Invalid merge scope")
        return MergeSourceExclusion((listOf(manifestEntry)+entries).map {
            MergeSourceExclusion.fingerprint(DocumentsContract.buildDocumentUri(authority,it.documentId).toString())
        })
    }

    /** Re-observe the selected manifest before the journal-owned merge.
     * Exact reviewed claim and per-part scoped reads, not a stable snapshot. */
    fun stageImportedSet(tree: Uri, parentId: String?, manifestEntry: DirectoryEntry,
                         entries: List<DirectoryEntry>, snapshot: DirectoryResult.Entries,
                         cancellation: CancellationSignal, manifest: SplitMerge.Manifest,
                         stager: PrivateCopyStager, id: UUID,
                         progress: (TransferProgress) -> Unit = {}): PrivateStageReceipt {
        val ordered = entries.toList()
        if (!SplitManifestImport.setEligible(manifestEntry,ordered,snapshot,manifest))
            throw IOException("Incomplete merge mapping")
        val observed = readImported(tree,parentId,manifestEntry,snapshot,cancellation)
        if (SplitMerge.encode(observed) != SplitMerge.encode(manifest))
            throw IOException("Reviewed manifest changed")
        return SplitManifestImport.stageSetObserved(manifestEntry,ordered,snapshot,manifest,stager,id,
            mergeSources(tree,manifestEntry,ordered),{ entry, consume ->
            scoped.read(tree,parentId,entry,snapshot,cancellation) { open,stopped,size ->
                consume(size,open,stopped)
            }
        },{ cancellation.isCanceled },progress)
    }

    fun readImported(tree: Uri, parentId: String?, entry: DirectoryEntry,
                     snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): SplitMerge.Manifest =
        scoped.read(tree,parentId,entry,snapshot,cancellation) { open,stopped,size ->
            SplitManifestImport.readObserved(entry,snapshot,size,open,stopped)
        }

    fun read(tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): SplitMerge.Manifest =
        scoped.read(tree,parentId,entry,snapshot,cancellation) { open,cancelled,observedSize ->
            SplitManifestPreview.readObserved(entry,snapshot,observedSize,open,cancelled)
        }
}
