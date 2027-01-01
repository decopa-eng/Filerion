package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import android.provider.DocumentsContract
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.MergeSourceExclusion
import com.decopa.filerion.core.PrivateCopyStager
import com.decopa.filerion.core.PrivateStageReceipt
import com.decopa.filerion.core.ZipCreation
import java.io.IOException
import java.util.UUID

internal object AppZipCreation {
    data class Prepared(val receipt: PrivateStageReceipt, val sources: MergeSourceExclusion?)

    fun stage(context: Context, tree: Uri, parentId: String?, entries: List<DirectoryEntry>,
              snapshot: DirectoryResult.Entries, cancellation: CancellationSignal,
              stager: PrivateCopyStager, id: UUID): Prepared {
        if (!ZipCreation.admitted(entries,snapshot)) throw IOException("Invalid ZIP selection")
        val authority = tree.authority ?: throw IOException("Missing source authority")
        val sources = if (entries.size == 1) null else MergeSourceExclusion(entries.map {
            MergeSourceExclusion.fingerprint(DocumentsContract.buildDocumentUri(authority,it.documentId).toString())
        })
        val reader = SafScopedReader(context)
        fun stopped() = cancellation.isCanceled
        return ZipCreation.create(entries,snapshot,::stopped,{ entry,consume ->
            reader.read(tree,parentId,entry,snapshot,cancellation) { open,cancelled,size ->
                consume(open,cancelled,size)
            }
        }) { open,length ->
            cancellation.throwIfCanceled()
            val receipt = stager.stageGeneratedArchive(id,open,length,sources,::stopped)
            Prepared(receipt,sources)
        }
    }
}
