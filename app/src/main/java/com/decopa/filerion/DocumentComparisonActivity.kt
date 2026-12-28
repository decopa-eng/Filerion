package com.decopa.filerion

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Process
import android.provider.DocumentsContract
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.decopa.filerion.core.DocumentComparison
import com.decopa.filerion.core.StagedCopy
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Explicit two-document read-only comparison; not a cloud connector or a
 * version-bound SyncPreview baseline. No persisted grant or document data. */
internal class DocumentComparisonActivity : Activity() {
    companion object {
        private const val PICK = 742
        private val worker = ThreadPoolExecutor(0,1,20L,TimeUnit.SECONDS,SynchronousQueue<Runnable>())
        private val canceller = ThreadPoolExecutor(0,1,20L,TimeUnit.SECONDS,SynchronousQueue<Runnable>())
    }
    private class Job {
        private val stopped = AtomicBoolean(false)
        val signal = CancellationSignal()
        fun cancelled(): Boolean = stopped.get()
        fun stop() {
            if (!stopped.compareAndSet(false,true)) return
            try { canceller.execute { try { signal.cancel() } catch (_: RuntimeException) { } } }
            catch (_: RejectedExecutionException) { }
        }
    }
    private var active = false
    private var picking = false
    private var returned: Pair<Uri,Uri>? = null
    private var job: Job? = null
    private var result: DocumentComparison.Result? = null
    private var notice: Int? = null
    private var screen = Any()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        render()
    }
    override fun onResume() {
        super.onResume()
        active = true
        val pair = returned
        returned = null
        if (pair != null) compare(pair) else render()
    }
    override fun onPause() {
        active = false
        job?.stop()
        job = null
        result = null
        notice = null
        render()
        super.onPause()
    }
    override fun onDestroy() {
        returned = null
        job?.stop()
        super.onDestroy()
    }
    @Suppress("DEPRECATION")
    private fun pick() {
        if (!active || picking || job != null) return
        result = null
        notice = null
        picking = true
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "*/*"
                addCategory(Intent.CATEGORY_OPENABLE)
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },PICK)
        } catch (_: Exception) {
            picking = false
            notice = R.string.compare_failed
            render()
        }
    }
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode != PICK || !picking) return
        picking = false
        if (resultCode != RESULT_OK) {
            if (active) render()
            return
        }
        val clip = data?.clipData
        // A single selection, mixed result or ambiguous item is not a pair.
        val a = if (clip?.itemCount == 2) clip.getItemAt(0).uri else null
        val b = if (clip?.itemCount == 2) clip.getItemAt(1).uri else null
        if (data == null || data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION == 0 ||
            a == null || b == null || a == b || data.data != null) {
            notice = R.string.compare_pair_required
            if (active) render()
            return
        }
        val pair = a to b
        if (active) compare(pair) else returned = pair
    }
    private fun open(uri: Uri, owner: Job): InputStream {
        if (owner.cancelled()) throw StagedCopy.Cancelled()
        if (uri.scheme != "content" || uri.authority.isNullOrBlank() ||
            !DocumentsContract.isDocumentUri(this,uri) ||
            checkUriPermission(uri,Process.myPid(),Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) != PackageManager.PERMISSION_GRANTED)
            throw IOException("Read unavailable")
        val descriptor = contentResolver.openAssetFileDescriptor(uri,"r",owner.signal)
            ?: throw IOException("Read unavailable")
        try {
            if (owner.cancelled()) throw StagedCopy.Cancelled()
            return descriptor.createInputStream()
        } catch (failure: Exception) {
            try { descriptor.close() } catch (_: Exception) { }
            throw failure
        }
    }
    private fun compare(pair: Pair<Uri,Uri>) {
        if (!active || job != null) return
        val owner = Job()
        job = owner
        result = null
        notice = R.string.compare_working
        render()
        try {
            worker.execute {
                val observed = try {
                    DocumentComparison.compare({ open(pair.first,owner) },
                        { open(pair.second,owner) },owner::cancelled)
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || job !== owner) return@runOnUiThread
                    job = null
                    result = if (owner.cancelled()) null else observed
                    notice = when {
                        owner.cancelled() -> R.string.compare_stopped
                        observed == null -> R.string.compare_failed
                        else -> null
                    }
                    render()
                }
            }
        } catch (_: RejectedExecutionException) {
            job = null
            notice = R.string.compare_failed
            render()
        }
    }
    private fun render() {
        screen = Any()
        val current = screen
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isSaveEnabled = false
            setOnApplyWindowInsetsListener { view,insets ->
                val pad = (16 * resources.displayMetrics.density).toInt()
                if (android.os.Build.VERSION.SDK_INT >= 30) {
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
        fun line(value: CharSequence) {
            column.addView(TextView(this).apply { text = value; textSize = 16f; isSaveEnabled = false })
        }
        fun button(label: Int, enabled: Boolean, action: () -> Unit) {
            column.addView(Button(this).apply {
                setText(label)
                isEnabled = active && enabled
                setOnClickListener { if (active && screen === current) action() }
            })
        }
        line(getString(R.string.compare_title))
        line(getString(R.string.compare_notice))
        button(R.string.compare_choose,!picking && job == null) { pick() }
        result?.let {
            line(getString(if (it.matched) R.string.compare_match else R.string.compare_different))
            line(getString(R.string.compare_sizes,it.firstBytes,it.secondBytes))
            line(getString(R.string.compare_result_notice))
        }
        notice?.let { line(getString(it)) }
        job?.let { owner ->
            button(R.string.compare_stop,!owner.cancelled()) {
                if (job === owner) {
                    owner.stop()
                    notice = R.string.compare_stopping
                    render()
                }
            }
        }
        button(android.R.string.cancel,true) { finish() }
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(column) })
    }
}
