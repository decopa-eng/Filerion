package com.decopa.filerion.storage

import android.content.Context
import android.os.SystemClock
import com.decopa.filerion.core.ProfileCatalog
import com.decopa.filerion.core.ProfileRecoveryWorkspace

/** Single process-owned entry point for NEW app-local profile workspaces.
 * No legacy AppCopyWorkspace migration or implicit initialization.
 * Call on worker; UI/profile switch and trusted authentication integration
 * must be completed before production exposure. */
internal object AppProfileWorkspace {
    private var owner: ProfileRecoveryWorkspace? = null
    @Synchronized fun get(context: Context): ProfileRecoveryWorkspace =
        owner ?: ProfileRecoveryWorkspace(
            ProfileCatalog(context.applicationContext.noBackupFilesDir.toPath().resolve("profiles-v1")),
            SystemClock::elapsedRealtime
        ).also { owner = it }
}
