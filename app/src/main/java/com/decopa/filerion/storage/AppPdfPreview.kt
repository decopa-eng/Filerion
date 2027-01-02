package com.decopa.filerion.storage

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.ImagePreviewPolicy
import com.decopa.filerion.core.PdfPreviewPolicy
import com.decopa.filerion.core.PdfPreviewWorkspace
import com.decopa.filerion.core.PreviewDimensions
import com.decopa.filerion.core.StagedCopy
import com.decopa.filerion.core.StagedCopyEvidence
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal data class PdfObservation(val bitmap: Bitmap,val page: Int,val pageCount: Int,
                                   val evidence: StagedCopyEvidence)

internal object AppPdfPreview {
    private var workspace: PdfPreviewWorkspace? = null
    @Synchronized private fun slot(context: Context): PdfPreviewWorkspace =
        workspace ?: PdfPreviewWorkspace(context.noBackupFilesDir.toPath().resolve("pdf-preview-v1"))
            .also { workspace = it }

    @Synchronized fun clearDisposable(context: Context,cancelled: () -> Boolean = { false }): Boolean =
        workspace?.clearDisposable(cancelled) ?: com.decopa.filerion.core.PreviewSlotCleanup.clear(
            context.noBackupFilesDir.toPath().resolve(com.decopa.filerion.core.PreviewSlotCleanup.Slot.PDF.directory),
            com.decopa.filerion.core.PreviewSlotCleanup.Slot.PDF,cancelled)

    fun read(context: Context, tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal,
             page: Int, approved: StagedCopyEvidence?): PdfObservation {
        if (!PdfPreviewPolicy.eligible(entry,snapshot) || page !in 0 until PdfPreviewPolicy.MAX_PAGES)
            throw IOException("Unsupported PDF preview")
        var owned: Bitmap? = null
        try {
            val observation = SafScopedReader(context).read(tree,parentId,entry,snapshot,cancellation) {
                    open,stopped,size ->
                slot(context).read(open,size,approved,stopped) { path,evidence ->
                    ParcelFileDescriptor.open(path.toFile(),ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                        val (image,count) = render(context,fd,page,cancellation)
                        owned = image
                        PdfObservation(image,page,count,evidence)
                    }
                }
            }
            owned = null
            return observation
        } finally { owned?.recycle() }
    }

    /** Called on the existing bounded worker; callbacks run on the main looper
     * without doing provider I/O. Late replies are never published. */
    @Suppress("DEPRECATION")
    private fun render(context: Context,fd: ParcelFileDescriptor,page: Int,
                       cancellation: CancellationSignal): Pair<Bitmap,Int> {
        cancellation.throwIfCanceled()
        val started = SystemClock.elapsedRealtime()
        val lock = Any()
        val done = CountDownLatch(1)
        var closed = false
        var received: Pair<Bitmap,Int>? = null
        fun complete(value: Pair<Bitmap,Int>?) {
            synchronized(lock) {
                if (closed || done.count == 0L) value?.first?.recycle()
                else {
                    received = value
                    done.countDown()
                }
            }
        }
        val callback = Messenger(Handler(Looper.getMainLooper()) { response ->
            var bitmap: Bitmap? = null
            try {
                if (response.what != PdfRenderService.RESULT || response.arg1 != page)
                    throw IOException("Invalid PDF response")
                val data = response.data.apply { classLoader = Bitmap::class.java.classLoader }
                bitmap = data.getParcelable<Bitmap>("page") ?: throw IOException("PDF render failed")
                PdfPreviewPolicy.checkPage(page,response.arg2)
                ImagePreviewPolicy.validateDecoded(bitmap.width,bitmap.height,bitmap.allocationByteCount,
                    PreviewDimensions(bitmap.width,bitmap.height))
                complete(bitmap to response.arg2)
                bitmap = null
            } catch (_: Exception) {
                bitmap?.recycle()
                complete(null)
            }
            true
        })
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                synchronized(lock) {
                    if (closed || done.count == 0L) return
                    try {
                        cancellation.throwIfCanceled()
                        PdfPreviewPolicy.checkRenderDeadline(started,SystemClock.elapsedRealtime())
                        Messenger(binder).send(Message.obtain(null,PdfRenderService.RENDER).apply {
                            arg1 = page
                            replyTo = callback
                            data = Bundle().apply { putParcelable("document",fd) }
                        })
                    } catch (_: Exception) { complete(null) }
                }
            }
            override fun onServiceDisconnected(name: ComponentName) { complete(null) }
            override fun onBindingDied(name: ComponentName) { complete(null) }
            override fun onNullBinding(name: ComponentName) { complete(null) }
        }
        var bound = false
        var transferred: Pair<Bitmap,Int>? = null
        var failure: Throwable? = null
        try {
            bound = context.bindService(Intent(context,PdfRenderService::class.java),
                connection,Context.BIND_AUTO_CREATE)
            if (!bound) throw IOException("PDF render service unavailable")
            while (!done.await(100,TimeUnit.MILLISECONDS)) {
                cancellation.throwIfCanceled()
                PdfPreviewPolicy.checkRenderDeadline(started,SystemClock.elapsedRealtime())
            }
            cancellation.throwIfCanceled()
            return synchronized(lock) {
                PdfPreviewPolicy.checkRenderDeadline(started,SystemClock.elapsedRealtime())
                val result = received ?: throw IOException("PDF rendering unavailable")
                transferred = result
                received = null
                result
            }
        } catch (t: Throwable) {
            val error = if (t is InterruptedException) {
                Thread.currentThread().interrupt()
                StagedCopy.Cancelled().also { it.initCause(t) }
            } else t
            failure = error
            throw error
        } finally {
            synchronized(lock) {
                closed = true
                received?.first?.recycle()
                received = null
            }
            if (bound) try { context.unbindService(connection) }
            catch (t: Throwable) {
                // Ownership has not reached the caller if unbinding fails.
                transferred?.first?.recycle()
                val original = failure
                if (original != null) original.addSuppressed(t) else throw t
            }
        }
    }
}
