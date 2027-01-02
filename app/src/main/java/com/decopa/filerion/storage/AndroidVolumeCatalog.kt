package com.decopa.filerion.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import com.decopa.filerion.core.VolumeCatalog
import java.io.IOException

internal class AndroidVolumeCatalog(private val context: Context) {
    @Suppress("DEPRECATION")
    fun observe(generation: Any): VolumeCatalog.Snapshot<Uri> {
        val manager = context.getSystemService(StorageManager::class.java)
            ?: throw IOException("Storage service unavailable")
        val volumes = manager.storageVolumes
        val rows = volumes.take(VolumeCatalog.MAX_ROWS).map { volume ->
            if (Thread.currentThread().isInterrupted) throw IOException("Observation cancelled")
            val state = when (volume.state) {
                Environment.MEDIA_MOUNTED -> VolumeCatalog.State.MOUNTED
                Environment.MEDIA_MOUNTED_READ_ONLY -> VolumeCatalog.State.READ_ONLY
                Environment.MEDIA_UNKNOWN -> VolumeCatalog.State.UNKNOWN
                else -> VolumeCatalog.State.UNAVAILABLE
            }
            val hint = if (state == VolumeCatalog.State.MOUNTED || state == VolumeCatalog.State.READ_ONLY) try {
                val intent = volume.createOpenDocumentTreeIntent()
                if (intent.action == Intent.ACTION_OPEN_DOCUMENT_TREE)
                    intent.getParcelableExtra<Uri>(DocumentsContract.EXTRA_INITIAL_URI)
                        ?.takeIf { it.scheme == "content" && !it.authority.isNullOrBlank() &&
                            it.toString().length <= 8192 }
                else null
            } catch (_: RuntimeException) { null } else null
            VolumeCatalog.Row(volume.getDescription(context).take(256),state,
                volume.isPrimary,volume.isRemovable,hint)
        }
        return VolumeCatalog.Snapshot(generation,rows,volumes.size <= VolumeCatalog.MAX_ROWS)
    }

    /** Notifications invalidate only advisory selection, not provider identity. */
    fun watch(onChange: () -> Unit): (() -> Unit)? {
        if (android.os.Build.VERSION.SDK_INT < 30) return null
        val manager = context.getSystemService(StorageManager::class.java) ?: return null
        val callback = object : StorageManager.StorageVolumeCallback() {
            override fun onStateChanged(volume: android.os.storage.StorageVolume) { onChange() }
        }
        manager.registerStorageVolumeCallback(context.mainExecutor,callback)
        return { manager.unregisterStorageVolumeCallback(callback) }
    }
}
