package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.ArchivePreviewObservation
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.PrivateCopyStager
import com.decopa.filerion.core.PrivateStageReceipt
import com.decopa.filerion.core.StagedCopyEvidence
import com.decopa.filerion.core.TarArchive
import com.decopa.filerion.core.TarMember
import com.decopa.filerion.core.TextPreview
import java.io.IOException
import java.util.UUID

internal object AppTarArchive {
    fun read(context: Context,tree: Uri,parentId: String?,entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries,cancellation: CancellationSignal): ArchivePreviewObservation<List<TarMember>> {
        if (!TarArchive.eligible(entry,snapshot)) throw IOException("TAR not eligible")
        return SafScopedReader(context).read(tree,parentId,entry,snapshot,cancellation) { source,stopped,size ->
            TarArchive.read(source,size,TarArchive.compressed(entry.displayName),stopped)
        }
    }
    fun readMemberText(context: Context,tree: Uri,parentId: String?,entry: DirectoryEntry,
                       snapshot: DirectoryResult.Entries,cancellation: CancellationSignal,
                       approved: StagedCopyEvidence,member: TarMember): TextPreview {
        if (!TarArchive.eligible(entry,snapshot) || !TarArchive.textEligible(member))
            throw IOException("TAR text not eligible")
        return SafScopedReader(context).read(tree,parentId,entry,snapshot,cancellation) { source,stopped,size ->
            TarArchive.readMemberText(source,size,TarArchive.compressed(entry.displayName),stopped,approved,member)
        }
    }

    fun stage(context: Context,tree: Uri,parentId: String?,entry: DirectoryEntry,
              snapshot: DirectoryResult.Entries,cancellation: CancellationSignal,approved: StagedCopyEvidence,
              member: TarMember,stager: PrivateCopyStager,id: UUID): PrivateStageReceipt {
        if (!TarArchive.eligible(entry,snapshot) || member.directory) throw IOException("TAR member not eligible")
        return stager.stageScoped(id,TarArchive.MAX_BYTES,member.bytes,{ cancellation.isCanceled }) { consume ->
            SafScopedReader(context).read(tree,parentId,entry,snapshot,cancellation) { source,stopped,size ->
                TarArchive.extract(source,size,TarArchive.compressed(entry.displayName),stopped,approved,member,consume)
            }
        }
    }
}
