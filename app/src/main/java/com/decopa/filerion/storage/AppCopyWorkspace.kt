package com.decopa.filerion.storage

import android.content.Context
import com.decopa.filerion.core.PrivateCopyStager
import com.decopa.filerion.core.BatchRunHistory
import com.decopa.filerion.core.ConditionalMoveJournal
import com.decopa.filerion.core.ConditionalPublicationJournal

/** One process-wide owner, including across Activity recreation. Call on a worker. */
internal object AppCopyWorkspace {
    private var instance: PrivateCopyStager? = null
    private var history: BatchRunHistory? = null
    @Synchronized fun batchHistory(context: Context): BatchRunHistory =
        history ?: BatchRunHistory(context.noBackupFilesDir.toPath().resolve("batch-history-v1"))
            .also { history = it }
    fun inspectBatches(context: Context,cancelled: () -> Boolean): BatchRunHistory.Review {
        val copyPath = context.noBackupFilesDir.toPath().resolve("verified-copy-v1")
        val stager = if (java.nio.file.Files.isDirectory(copyPath,java.nio.file.LinkOption.NOFOLLOW_LINKS))
            get(context) else null
        return batchHistory(context).inspect(cancelled) { id -> stager?.checkpoint(id) }
    }
    fun forgetBatch(context: Context,row: BatchRunHistory.Row,cancelled: () -> Boolean) {
        val copyPath = context.noBackupFilesDir.toPath().resolve("verified-copy-v1")
        if (!java.nio.file.Files.isDirectory(copyPath,java.nio.file.LinkOption.NOFOLLOW_LINKS))
            throw java.io.IOException("Copy workspace unavailable")
        val stager = get(context)
        batchHistory(context).forget(row,cancelled,stager::checkpoint)
    }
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
