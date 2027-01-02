package com.decopa.filerion

import android.app.Activity
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import com.decopa.filerion.core.VisibleMediaCollection
import com.decopa.filerion.core.DisplayLabel
import com.decopa.filerion.storage.AndroidVisibleMediaCollection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Process
import android.provider.MediaStore
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.decopa.filerion.core.ExportRequestCodes
import com.decopa.filerion.core.SelectedMedia
import com.decopa.filerion.storage.observedInputStream
import java.io.IOException
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** System Photo Picker scope only. No collection grant, persistent URI,
 * external launch, media mutation, or saved derivatives. */
internal class SelectedMediaActivity : Activity() {
    companion object {
        private const val NEXT_CODE = "media_next_code"
        private val worker = ThreadPoolExecutor(0,1,20L,TimeUnit.SECONDS,SynchronousQueue<Runnable>())
        private val canceller = ThreadPoolExecutor(0,1,20L,TimeUnit.SECONDS,SynchronousQueue<Runnable>())
    }
    private class Job {
        val signal = CancellationSignal()
        private val stopped = AtomicBoolean(false)
        fun cancelled() = stopped.get()
        fun stop() {
            if (!stopped.compareAndSet(false,true)) return
            try { canceller.execute { try { signal.cancel() } catch (_: RuntimeException) {} } }
            catch (_: RejectedExecutionException) {}
        }
    }
    private var active = false
    private var picking = false
    private var codes = ExportRequestCodes()
    private var selected: List<Uri> = emptyList()
    private var job: Job? = null
    private var result: List<SelectedMedia.Result>? = null
    private var notice: Int? = null
    private var screen = Any()
    private var collection: VisibleMediaCollection.Page? = null
    private var collectionObserver: ContentObserver? = null
    private var collectionJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        codes = ExportRequestCodes(savedInstanceState?.getInt(NEXT_CODE,ExportRequestCodes.LAST+1)
            ?: ExportRequestCodes.FIRST)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        render()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(NEXT_CODE,codes.nextUnused)
        super.onSaveInstanceState(outState)
    }
    override fun onResume() { super.onResume(); active = true; render() }
    override fun onPause() {
        active = false
        clearCollection()
        job?.stop()
        job = null
        selected = emptyList()
        result = null
        notice = null
        render()
        super.onPause()
    }
    override fun onDestroy() {
        codes.clear()
        clearCollection()
        picking = false
        selected = emptyList()
        result = null
        job?.stop()
        super.onDestroy()
    }
    private fun hasRead(uri: Uri): Boolean = try {
        uri.scheme == "content" && uri.authority == MediaStore.AUTHORITY &&
            uri.toString().length <= 8192 &&
            checkUriPermission(uri,Process.myPid(),Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION) ==
                PackageManager.PERMISSION_GRANTED
    } catch (_: RuntimeException) { false }

    @Suppress("DEPRECATION")
    private fun pick() {
        if (Build.VERSION.SDK_INT < 33 || !active || picking || job != null) return
        val code = codes.allocate() ?: return
        clearCollection()
        selected = emptyList()
        result = null
        notice = null
        picking = true
        render()
        try {
            val max = minOf(SelectedMedia.MAX_ITEMS,MediaStore.getPickImagesMaxLimit())
            if (max < 2) throw IOException("Multi-selection unavailable")
            startActivityForResult(Intent(MediaStore.ACTION_PICK_IMAGES).apply {
                putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX,max)
                putExtra(Intent.EXTRA_LOCAL_ONLY,true)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },code)
        } catch (_: Exception) {
            codes.clear()
            picking = false
            notice = R.string.selected_media_failed
            render()
        }
    }
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int,resultCode: Int,data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (!picking || !codes.consume(requestCode)) return
        picking = false
        selected = emptyList()
        result = null
        if (resultCode == RESULT_OK) {
            val clip = data?.clipData
            val rows = try {
                if (data == null || data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION == 0) null
                else SelectedMedia.resolve(data.data,clip?.itemCount,{ clip?.getItemAt(it)?.uri },::hasRead)
            } catch (_: RuntimeException) { null }
            if (rows == null) notice = R.string.selected_media_failed
            else selected = rows
        }
        if (active) render()
    }

    private fun clearCollection() {
        val observer = collectionObserver
        collectionObserver = null
        if (observer != null) try { contentResolver.unregisterContentObserver(observer) }
            catch (_: RuntimeException) {}
        collectionJob?.let { owner ->
            owner.stop()
            if (job === owner) job = null
        }
        collectionJob = null
        collection = null
    }

    private fun listCollection(kind: VisibleMediaCollection.Kind,next: Boolean = false) {
        if (!active || picking || job != null) return
        val old = collection
        val after = if (next) old?.takeIf { it.kind == kind }?.nextAfter ?: return else 0L
        val expected = if (next) old?.stamp else null
        clearCollection()
        selected = emptyList()
        result = null
        val owner = Job()
        job = owner
        collectionJob = owner
        notice = R.string.selected_media_working
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                if (collectionObserver !== this) return
                clearCollection()
                notice = R.string.visible_media_changed
                if (active) render()
            }
        }
        collectionObserver = observer
        try {
            contentResolver.registerContentObserver(AndroidVisibleMediaCollection.uri(kind),true,observer)
        } catch (_: RuntimeException) {
            clearCollection()
            notice = R.string.visible_media_failed
            render()
            return
        }
        render()
        try {
            worker.execute {
                var denied = false
                val page = try {
                    AndroidVisibleMediaCollection(applicationContext).page(kind,after,expected,
                        owner.signal,owner::cancelled)
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || job !== owner || collectionJob !== owner ||
                        collectionObserver !== observer) return@runOnUiThread
                    job = null
                    collectionJob = null
                    if (page == null || owner.cancelled()) {
                        clearCollection()
                        notice = if (denied) R.string.access_denied else R.string.visible_media_failed
                    } else {
                        collection = page
                        notice = null
                    }
                    render()
                }
            }
        } catch (_: RejectedExecutionException) {
            clearCollection()
            notice = R.string.visible_media_failed
            render()
        }
    }

    private fun inspect() {
        if (!active || picking || job != null || selected.isEmpty()) return
        val rows = selected
        val owner = Job()
        result = null
        job = owner
        notice = R.string.selected_media_working
        render()
        try {
            worker.execute {
                var denied = false
                val observed = try {
                    SelectedMedia.inspect(rows,::hasRead,{ contentResolver.getType(it) },
                        { uri,limit ->
                            owner.signal.throwIfCanceled()
                            val fd = if (Build.VERSION.SDK_INT >= 36)
                                MediaStore.openAssetFileDescriptor(contentResolver,uri,"r",owner.signal)
                            else contentResolver.openAssetFileDescriptor(uri,"r",owner.signal)
                            fd?.observedInputStream(limit,owner::cancelled)
                                ?: throw IOException("Selected media stream unavailable")
                        },owner::cancelled)
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || job !== owner || selected !== rows) return@runOnUiThread
                    job = null
                    if (denied || !rows.all(::hasRead)) {
                        selected = emptyList()
                        result = null
                        notice = R.string.access_denied
                    } else {
                        result = if (owner.cancelled()) null else observed
                        notice = if (result == null) R.string.selected_media_failed else null
                    }
                    render()
                }
            }
        } catch (_: RejectedExecutionException) {
            job = null
            notice = R.string.selected_media_failed
            render()
        }
    }
    private fun render() {
        if (active && selected.isNotEmpty() && !selected.all(::hasRead)) {
            job?.stop()
            job = null
            selected = emptyList()
            result = null
            notice = R.string.access_denied
        }
        screen = Any()
        val current = screen
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isSaveEnabled = false
            setOnApplyWindowInsetsListener { view,insets ->
                val pad = (16*resources.displayMetrics.density).toInt()
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    view.setPadding(bars.left+pad,bars.top+pad,bars.right+pad,bars.bottom+pad)
                } else {
                    @Suppress("DEPRECATION")
                    view.setPadding(insets.systemWindowInsetLeft+pad,insets.systemWindowInsetTop+pad,
                        insets.systemWindowInsetRight+pad,insets.systemWindowInsetBottom+pad)
                }
                insets
            }
        }
        fun line(value: String) { column.addView(TextView(this).apply {
            text = value
            textSize = 16f
            isSaveEnabled = false
        }) }
        fun button(label: Int,enabled: Boolean,action: () -> Unit) {
            column.addView(Button(this).apply {
                setText(label)
                isEnabled = active && enabled
                setOnClickListener { if (active && screen === current) action() }
            })
        }
        line(getString(R.string.selected_media_title))
        line(getString(R.string.selected_media_notice))
        if (Build.VERSION.SDK_INT < 33) line(getString(R.string.selected_media_unsupported))
        button(R.string.selected_media_choose,Build.VERSION.SDK_INT >= 33 && !picking && job == null) { pick() }
        if (selected.isNotEmpty()) line(getString(R.string.selected_media_count,selected.size))
        button(R.string.selected_media_inspect,selected.isNotEmpty() && !picking && job == null) { inspect() }
        line(getString(R.string.visible_media_notice))
        button(R.string.visible_media_images,!picking && job == null) {
            listCollection(VisibleMediaCollection.Kind.IMAGES)
        }
        button(R.string.visible_media_videos,!picking && job == null) {
            listCollection(VisibleMediaCollection.Kind.VIDEOS)
        }
        collection?.let { page ->
            line(getString(R.string.visible_media_page,
                getString(if (page.kind == VisibleMediaCollection.Kind.IMAGES)
                    R.string.visible_media_images else R.string.visible_media_videos),page.rows.size))
            for (row in page.rows) {
                line(getString(R.string.visible_media_row,DisplayLabel.safe(row.name).take(256),
                    row.mime ?: getString(R.string.visible_media_unknown),
                    row.bytes?.let { android.text.format.Formatter.formatFileSize(this,it) }
                        ?: getString(R.string.visible_media_unknown)))
            }
            if (page.nextAfter != null) button(R.string.visible_media_next,!picking && job == null) {
                listCollection(page.kind,true)
            } else if (page.moreObserved) line(getString(R.string.visible_media_no_paging))
            else line(getString(R.string.visible_media_end))
        }
        if (job != null) button(R.string.cancel_read,true) {
            clearCollection()
            job?.stop()
            job = null
            result = null
            notice = R.string.query_cancelled
            render()
        }
        notice?.let { line(getString(it)) }
        result?.forEachIndexed { index,row ->
            line(getString(R.string.selected_media_row,index+1,row.mime,
                android.text.format.Formatter.formatFileSize(this,row.evidence.bytes),row.evidence.sha256))
        }
        button(android.R.string.cancel,true) { finish() }
        setContentView(ScrollView(this).apply { isSaveEnabled = false; addView(column) })
    }
}
