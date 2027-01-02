package com.decopa.filerion.storage

import android.content.Context
import com.decopa.filerion.core.PrivateCopyStager
import com.decopa.filerion.core.ConditionalMoveJournal
import com.decopa.filerion.core.ConditionalPublicationJournal

/** One process-wide owner, including across Activity recreation. Call on a worker. */
internal object AppCopyWorkspace {
    private var instance: PrivateCopyStager? = null
    /** Separate no-backup namespace, observed only; no creation or authority. */
    fun inspectMoves(context: Context,cancelled: () -> Boolean): ConditionalMoveJournal.Companion.Review =
        ConditionalMoveJournal.inspect(context.noBackupFilesDir.toPath().resolve("conditional-move-v1"),cancelled)
    fun inspectPublications(context: Context,cancelled: () -> Boolean) =
        ConditionalPublicationJournal.inspect(context.noBackupFilesDir.toPath()
            .resolve("conditional-publication-v1"),cancelled)
    @Synchronized fun get(context: Context): PrivateCopyStager {
        instance?.let { return it }
        return PrivateCopyStager(context.noBackupFilesDir.toPath().resolve("verified-copy-v1"))
            .also { instance = it }
    }
}
