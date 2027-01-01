package com.decopa.filerion.storage

import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import com.decopa.filerion.core.ImagePreviewPolicy
import com.decopa.filerion.core.PdfPreviewPolicy

/** Private isolated process; no provider grant, app storage access or network
 * permission. Only a read-only seekable descriptor crosses the boundary. */
class PdfRenderService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var endpoint: Messenger

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("pdf-render").apply { start() }
        endpoint = Messenger(Handler(thread.looper) { request ->
            if (request.what == RENDER) render(request)
            true
        })
    }
    override fun onBind(intent: Intent): IBinder = endpoint.binder
    override fun onDestroy() {
        thread.quitSafely()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun render(request: Message) {
        var bitmap: Bitmap? = null
        var count = 0
        val pageIndex = request.arg1
        try {
            val data = request.data.apply { classLoader = ParcelFileDescriptor::class.java.classLoader }
            val fd = data.getParcelable<ParcelFileDescriptor>("document")
                ?: throw java.io.IOException("Missing PDF descriptor")
            val renderer = try { PdfRenderer(fd) }
                catch (t: Throwable) { fd.close(); throw t }
            renderer.use { pdf ->
                count = pdf.pageCount
                PdfPreviewPolicy.checkPage(pageIndex,count)
                pdf.openPage(pageIndex).use { page ->
                    val target = ImagePreviewPolicy.dimensions(page.width,page.height)
                    val output = Bitmap.createBitmap(target.width,target.height,Bitmap.Config.ARGB_8888)
                    bitmap = output
                    output.eraseColor(Color.WHITE)
                    page.render(output,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    ImagePreviewPolicy.validateDecoded(output.width,output.height,output.allocationByteCount,target)
                }
            }
        } catch (_: Exception) {
            bitmap?.recycle()
            bitmap = null
        }
        try {
            val reply = Message.obtain(null,RESULT).apply {
                arg1 = pageIndex
                arg2 = count
                data = Bundle().apply { putParcelable("page",bitmap) }
            }
            request.replyTo?.send(reply)
        } catch (_: Exception) { }
        finally { bitmap?.recycle() }
    }

    companion object {
        internal const val RENDER = 1
        internal const val RESULT = 2
    }
}
