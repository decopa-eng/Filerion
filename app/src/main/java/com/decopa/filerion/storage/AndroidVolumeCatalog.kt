package com.decopa.filerion.storage

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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

    /** Observed changes invalidate live sessions, never identify the backing
     * provider or grant access. Keep the listener scoped to its Activity owner. */
    fun watch(onChange: () -> Unit): (() -> Unit)? {
        if (android.os.Build.VERSION.SDK_INT < 30) return watchLegacyMedia(onChange)
        val manager = context.getSystemService(StorageManager::class.java) ?: return null
        val callback = object : StorageManager.StorageVolumeCallback() {
            override fun onStateChanged(volume: android.os.storage.StorageVolume) { onChange() }
        }
        manager.registerStorageVolumeCallback(context.mainExecutor,callback)
        return { manager.unregisterStorageVolumeCallback(callback) }
    }

    /** API 29 predates StorageVolumeCallback. Register only documented
     * system media lifecycle broadcasts, never interpret their paths as
     * identities, and never register a manifest receiver or background worker.
     * Initial sticky delivery is a snapshot, not a new detach/mount event.
     * Receiver export flags were introduced in API 33; this branch is API 29. */
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun watchLegacyMedia(onChange: () -> Unit): () -> Unit {
        val actions = setOf(
            Intent.ACTION_MEDIA_MOUNTED, Intent.ACTION_MEDIA_CHECKING,
            Intent.ACTION_MEDIA_UNMOUNTED, Intent.ACTION_MEDIA_EJECT,
            Intent.ACTION_MEDIA_UNMOUNTABLE, Intent.ACTION_MEDIA_REMOVED,
            Intent.ACTION_MEDIA_BAD_REMOVAL
        )
        val filter = IntentFilter().apply {
            actions.forEach { addAction(it) }
            addDataScheme("file")
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val event = intent ?: return
                if (!isInitialStickyBroadcast && event.action in actions &&
                    event.data?.scheme == "file") onChange()
            }
        }
        context.registerReceiver(receiver,filter)
        return { context.unregisterReceiver(receiver) }
    }
}
