package com.decopa.filerion.storage

import android.content.ContentResolver
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.MediaStore
import com.decopa.filerion.core.VisibleMediaCollection
import java.io.IOException

/** Primary shared storage, OS-visible metadata only. No permission request,
 * path query, item-URI construction, or read/write admission. */
internal class AndroidVisibleMediaCollection(private val context: Context) {
    companion object {
        fun uri(kind: VisibleMediaCollection.Kind) = when (kind) {
            VisibleMediaCollection.Kind.IMAGES -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            VisibleMediaCollection.Kind.VIDEOS -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
    }
    fun page(kind: VisibleMediaCollection.Kind,after: Long,expected: VisibleMediaCollection.Stamp?,
             signal: CancellationSignal,cancelled: () -> Boolean): VisibleMediaCollection.Page {
        fun check() {
            signal.throwIfCanceled()
            if (cancelled() || Thread.currentThread().isInterrupted) throw IOException("Collection cancelled")
        }
        fun stamp(): VisibleMediaCollection.Stamp? {
            check()
            val volume = MediaStore.VOLUME_EXTERNAL_PRIMARY
            if (volume !in MediaStore.getExternalVolumeNames(context))
                throw IOException("Primary media volume unavailable")
            if (Build.VERSION.SDK_INT < 30) return null
            val version = MediaStore.getVersion(context,volume)
                ?: throw IOException("Missing collection version")
            val generation = MediaStore.getGeneration(context,volume)
            if (MediaStore.getVersion(context,volume) != version)
                throw IOException("Collection version changed")
            check()
            return VisibleMediaCollection.Stamp(version,generation)
        }
        val before = stamp()
        if (after > 0 && (expected == null || expected != before))
            throw IOException("Collection changed; restart listing")
        val id = MediaStore.MediaColumns._ID
        val name = MediaStore.MediaColumns.DISPLAY_NAME
        val mime = MediaStore.MediaColumns.MIME_TYPE
        val size = MediaStore.MediaColumns.SIZE
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION,"$id > ?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,arrayOf(after.toString()))
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS,arrayOf(id))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION,ContentResolver.QUERY_SORT_DIRECTION_ASCENDING)
            putInt(ContentResolver.QUERY_ARG_LIMIT,VisibleMediaCollection.PAGE_SIZE+1)
        }
        val cursor = context.contentResolver.query(uri(kind),arrayOf(id,name,mime,size),args,signal)
            ?: throw IOException("Collection unavailable")
        return cursor.use { c ->
            c.providerQueryState().requireReady()
            val i = c.getColumnIndexOrThrow(id)
            val n = c.getColumnIndexOrThrow(name)
            val m = c.getColumnIndex(mime)
            val b = c.getColumnIndex(size)
            val rows = sequence {
                while (true) {
                    check()
                    if (!c.moveToNext()) break
                    check()
                    yield(VisibleMediaCollection.Row(
                        c.strictProviderInteger(i) ?: throw IOException("Missing media identity"),
                        c.strictProviderText(n) ?: throw IOException("Missing media name"),
                        c.strictProviderText(m),c.strictProviderInteger(b)?.takeIf { it >= 0 }))
                }
            }
            VisibleMediaCollection.collect(kind,after,expected,before,rows,
                { signal.isCanceled || cancelled() || Thread.currentThread().isInterrupted },::stamp)
                .also { c.providerQueryState().requireReady() }
        }.also { check() }
    }
}
