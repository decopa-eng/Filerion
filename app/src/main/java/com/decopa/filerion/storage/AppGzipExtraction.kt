package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.GzipExtraction
import com.decopa.filerion.core.PrivateCopyStager
import com.decopa.filerion.core.PrivateStageReceipt
import java.io.IOException
import java.util.UUID

/** The complete member, source closure and post-read scope checks all precede VERIFIED. */
internal object AppGzipExtraction {
    fun stage(context: Context,tree: Uri,parentId: String?,entry: DirectoryEntry,
              snapshot: DirectoryResult.Entries,cancellation: CancellationSignal,
              stager: PrivateCopyStager,id: UUID): PrivateStageReceipt {
        if (!GzipExtraction.eligible(entry,snapshot)) throw IOException("GZIP not eligible")
        return stager.stageScoped(id,GzipExtraction.MAX_EXPANDED,null,{ cancellation.isCanceled }) { consume ->
            SafScopedReader(context).read(tree,parentId,entry,snapshot,cancellation) { source,stopped,size ->
                consume({ GzipExtraction.open(source(),size,stopped) },stopped)
            }
        }
    }
}
