package com.decopa.filerion.storage

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.ApkLayout
import com.decopa.filerion.core.ApkLayoutPreview
import com.decopa.filerion.core.OfficePackagePreview
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.ZipMember
import com.decopa.filerion.core.ZipPreviewPolicy
import com.decopa.filerion.core.ZipPreviewWorkspace
import java.io.IOException

/** A process-wide owner serializes disposable preview access across Activity instances. */
internal object AppZipPreview {
    private var instance: ZipPreviewWorkspace? = null
    @Synchronized private fun workspace(context: Context): ZipPreviewWorkspace =
        instance ?: ZipPreviewWorkspace(context.noBackupFilesDir.toPath().resolve("zip-preview-v1"))
            .also { instance = it }

    fun readOffice(context: Context, tree: Uri, parentId: String?, entry: DirectoryEntry,
                   snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): OfficePackagePreview.Layout {
        val kind = OfficePackagePreview.kind(entry,snapshot) ?: throw IOException("Office package not eligible")
        cancellation.throwIfCanceled()
        return SafScopedReader(context).read(tree,parentId,entry,snapshot,cancellation) { source, cancelled, size ->
            OfficePackagePreview.inspect(kind,workspace(context).read(source,size,cancelled),cancelled)
        }
    }

    fun readApk(context: Context, tree: Uri, parentId: String?, entry: DirectoryEntry,
                snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): ApkLayout {
        if (!ApkLayoutPreview.eligible(entry,snapshot)) throw IOException("APK layout not eligible")
        cancellation.throwIfCanceled()
        return SafScopedReader(context).read(tree,parentId,entry,snapshot,cancellation) { source, cancelled, observedSize ->
            ApkLayoutPreview.inspect(workspace(context).read(source,observedSize,cancelled),cancelled)
        }
    }

    fun read(context: Context, tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): List<ZipMember> {
        if (!ZipPreviewPolicy.eligible(entry, snapshot)) throw IOException("ZIP preview not eligible")
        cancellation.throwIfCanceled()
        return SafScopedReader(context).read(tree, parentId, entry, snapshot, cancellation) { source, cancelled, observedSize ->
            workspace(context).read(source, observedSize, cancelled)
        }
    }
}
