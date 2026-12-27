package com.decopa.filerion.storage

import android.content.Context
import com.decopa.filerion.core.PrivateCopyStager

/** One process-wide owner, including across Activity recreation. Call on a worker. */
internal object AppCopyWorkspace {
    private var instance: PrivateCopyStager? = null
    @Synchronized fun get(context: Context): PrivateCopyStager {
        instance?.let { return it }
        return PrivateCopyStager(context.noBackupFilesDir.toPath().resolve("verified-copy-v1"))
            .also { instance = it }
    }
}
