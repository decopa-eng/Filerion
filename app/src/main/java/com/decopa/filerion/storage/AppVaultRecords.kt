package com.decopa.filerion.storage

import android.content.Context
import com.decopa.filerion.core.VaultDeviceKeys
import com.decopa.filerion.core.VaultDeviceRecordStore

/** Unwired, process-wide owner. Worker-only; no file access on construction.
 * Android noBackupFilesDir is the trusted app-private parent. */
internal object AppVaultRecords {
    private var instance: VaultDeviceRecordStore? = null
    @Synchronized fun get(context: Context): VaultDeviceRecordStore {
        instance?.let { return it }
        return VaultDeviceRecordStore(
            context.applicationContext.noBackupFilesDir.toPath().resolve("vault-device-records-v1"),
            VaultDeviceKeys(AndroidVaultDeviceKeyStore)
        ).also { instance = it }
    }
}
