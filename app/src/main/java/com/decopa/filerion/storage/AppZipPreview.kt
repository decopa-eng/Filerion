package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.ApkLayout
import com.decopa.filerion.core.ArchivePreviewObservation
import com.decopa.filerion.core.ApkLayoutPreview
import com.decopa.filerion.core.OfficePackagePreview
import com.decopa.filerion.core.DocxTextPreview
import com.decopa.filerion.core.OfficePartTextPreview
import com.decopa.filerion.core.EpubTextPreview
import com.decopa.filerion.core.TextPreview
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.ZipMember
import com.decopa.filerion.core.ZipPreviewPolicy
import com.decopa.filerion.core.ZipPreviewWorkspace
import java.io.IOException
import java.util.UUID
import com.decopa.filerion.core.PrivateCopyStager
import com.decopa.filerion.core.PrivateStageReceipt
import com.decopa.filerion.core.StagedCopyEvidence
import com.decopa.filerion.core.ZipExtractionPolicy
import com.decopa.filerion.core.ZipMemberTextPolicy

/** A process-wide owner serializes disposable preview access across Activity instances. */
internal object AppZipPreview {
    private var instance: ZipPreviewWorkspace? = null
    @Synchronized private fun workspace(context: Context): ZipPreviewWorkspace =
        instance ?: ZipPreviewWorkspace(context.noBackupFilesDir.toPath().resolve("zip-preview-v1"))
            .also { instance = it }

    @Synchronized fun clearDisposable(context: Context,cancelled: () -> Boolean = { false }): Boolean =
        instance?.clearDisposable(cancelled) ?: com.decopa.filerion.core.PreviewSlotCleanup.clear(
            context.noBackupFilesDir.toPath().resolve(com.decopa.filerion.core.PreviewSlotCleanup.Slot.ZIP.directory),
            com.decopa.filerion.core.PreviewSlotCleanup.Slot.ZIP,cancelled)

    fun readEpubText(context: Context, tree: Uri, parentId: String?, entry: DirectoryEntry,
                     snapshot: DirectoryResult.Entries, cancellation: CancellationSignal,
                     chapter: Int, approved: StagedCopyEvidence?): ArchivePreviewObservation<EpubTextPreview.Chapter> {
        if (!EpubTextPreview.eligible(entry,snapshot)) throw IOException("EPUB text not eligible")
        return SafScopedReader(context).read(tree,parentId,entry,snapshot,cancellation) { source,stopped,size ->
            workspace(context).readEpubText(source,size,chapter,approved,stopped)
        }
    }

    fun readOfficeText(context: Context,tree: Uri,parentId: String?,entry: DirectoryEntry,
                       snapshot: DirectoryResult.Entries,cancellation: CancellationSignal,index: Int,
                       approved: StagedCopyEvidence?): ArchivePreviewObservation<OfficePartTextPreview.Part> {
        val kind = OfficePackagePreview.kind(entry,snapshot) ?: throw IOException("Office text not eligible")
        if (!OfficePartTextPreview.eligible(entry,snapshot)) throw IOException("Office text not eligible")
        return SafScopedReader(context).read(tree,parentId,entry,snapshot,cancellation) { source,stopped,size ->
            workspace(context).readOfficeText(source,size,kind,index,approved,stopped)
        }
    }

    fun readDocxText(context: Context, tree: Uri, parentId: String?, entry: DirectoryEntry,
                     snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): TextPreview {
        if (!DocxTextPreview.eligible(entry,snapshot)) throw IOException("DOCX text not eligible")
        return SafScopedReader(context).read(tree,parentId,entry,snapshot,cancellation) { source,stopped,size ->
            workspace(context).readDocxText(source,size,stopped)
        }
    }

    fun readOffice(context: Context, tree: Uri, parentId: String?, entry: DirectoryEntry,
                   snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): ArchivePreviewObservation<OfficePackagePreview.Layout> {
        val kind = OfficePackagePreview.kind(entry,snapshot) ?: throw IOException("Office package not eligible")
        cancellation.throwIfCanceled()
        return SafScopedReader(context).read(tree,parentId,entry,snapshot,cancellation) { source, cancelled, size ->
            val observed = workspace(context).readObservation(source,size,cancelled)
            ArchivePreviewObservation(OfficePackagePreview.inspect(kind,observed.value,cancelled),observed.evidence)
        }
    }

    fun readApk(context: Context, tree: Uri, parentId: String?, entry: DirectoryEntry,
                snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): ArchivePreviewObservation<ApkLayout> {
        if (!ApkLayoutPreview.eligible(entry,snapshot)) throw IOException("APK layout not eligible")
        cancellation.throwIfCanceled()
        return SafScopedReader(context).read(tree,parentId,entry,snapshot,cancellation) { source, cancelled, observedSize ->
            val observed = workspace(context).readObservation(source,observedSize,cancelled)
            ArchivePreviewObservation(ApkLayoutPreview.inspect(observed.value,cancelled),observed.evidence)
        }
    }

    fun readMemberText(context: Context,tree: Uri,parentId: String?,entry: DirectoryEntry,
                       snapshot: DirectoryResult.Entries,cancellation: CancellationSignal,
                       approved: StagedCopyEvidence,member: ZipMember): TextPreview {
        if (!ZipPreviewPolicy.eligible(entry,snapshot) || !ZipMemberTextPolicy.eligible(member))
            throw IOException("ZIP text not eligible")
        return SafScopedReader(context).read(tree,parentId,entry,snapshot,cancellation) { source,stopped,size ->
            workspace(context).readMemberText(source,size,approved,member,stopped)
        }
    }

    fun stageMember(context: Context, tree: Uri, parentId: String?, entry: DirectoryEntry,
                    snapshot: DirectoryResult.Entries, cancellation: CancellationSignal,
                    approved: StagedCopyEvidence, member: ZipMember,
                    stager: PrivateCopyStager, id: UUID): PrivateStageReceipt {
        if (!ZipPreviewPolicy.eligible(entry,snapshot) || !ZipExtractionPolicy.eligible(member))
            throw IOException("ZIP member not eligible")
        return stager.stageScoped(id,ZipExtractionPolicy.MAX_MEMBER_BYTES,member.bytes,
            { cancellation.isCanceled }) { consume ->
            SafScopedReader(context).read(tree,parentId,entry,snapshot,cancellation) { source,stopped,size ->
                workspace(context).extract(source,size,approved,member,stopped,consume)
            }
        }
    }

    fun read(context: Context, tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): ArchivePreviewObservation<List<ZipMember>> {
        if (!ZipPreviewPolicy.eligible(entry, snapshot)) throw IOException("ZIP preview not eligible")
        cancellation.throwIfCanceled()
        return SafScopedReader(context).read(tree, parentId, entry, snapshot, cancellation) { source, cancelled, observedSize ->
            workspace(context).readObservation(source, observedSize, cancelled)
        }
    }
}
