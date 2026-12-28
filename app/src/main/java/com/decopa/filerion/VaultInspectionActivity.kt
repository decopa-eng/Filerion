package com.decopa.filerion

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.provider.DocumentsContract
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.decopa.filerion.core.VaultBackupInspection
import com.decopa.filerion.core.VaultRecoveryCode
import com.decopa.filerion.core.TransferProgress
import com.decopa.filerion.core.TransferSampler
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Foreground read-only check; no persisted permission, code, key, restore
 * or content export. At most one provider read across Activity instances. */
internal class VaultInspectionActivity : Activity() {
    companion object {
        private const val PICK = 731
        private val worker = ThreadPoolExecutor(0, 1, 20L, TimeUnit.SECONDS,
            SynchronousQueue<Runnable>())
    }
    private var active = false
    private var picker = false
    private var returned: Uri? = null
    private var selected: Uri? = null
    private var preview: VaultBackupInspection.Preview? = null
    private var result: VaultBackupInspection.Result? = null
    private var job: AtomicBoolean? = null
    private var notice: Int? = null
    private var code: EditText? = null
    private var screen = Any()
    private var progressText: TextView? = null
    private var progressBar: ProgressBar? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        render()
    }

    override fun onResume() {
        super.onResume()
        active = true
        val uri = returned
        returned = null
        if (uri != null) inspect(uri) else render()
    }

    override fun onPause() {
        active = false
        job?.set(true)
        job = null
        code?.text?.clear()
        selected = null
        preview = null
        result = null
        notice = null
        render()
        super.onPause()
    }

    override fun onDestroy() {
        returned = null
        job?.set(true)
        code?.text?.clear()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun pick() {
        if (!active || picker || job != null) return
        picker = true
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "*/*"
                addCategory(Intent.CATEGORY_OPENABLE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, PICK)
        } catch (_: Exception) {
            picker = false
            notice = R.string.vault_inspect_failed
            render()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK || !picker) return
        picker = false
        val uri = data?.data
        if (resultCode == RESULT_OK && uri != null &&
            data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0) {
            if (active) inspect(uri) else returned = uri
        } else if (active) render()
    }

    private fun open(uri: Uri): InputStream {
        if (uri.scheme != "content" || uri.authority.isNullOrBlank() ||
            !DocumentsContract.isDocumentUri(this, uri) ||
            checkUriPermission(uri, Process.myPid(), Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) != PackageManager.PERMISSION_GRANTED)
            throw IOException("Read unavailable")
        return contentResolver.openInputStream(uri) ?: throw IOException("Read unavailable")
    }

    private fun inspect(uri: Uri) {
        if (!active || job != null) return
        selected = null
        preview = null
        result = null
        dispatch(null, { cancelled, _ -> VaultBackupInspection.inspect({ open(uri) }, cancelled) }) {
            selected = uri
            preview = it
        }
    }

    private fun verify(uri: Uri, expected: VaultBackupInspection.Preview, entered: CharArray) {
        if (!active || job != null || selected != uri || preview != expected) {
            entered.fill('\u0000')
            return
        }
        result = null
        dispatch(entered, { cancelled, progress ->
            VaultBackupInspection.verifyObserved(expected, entered, VaultBackupInspection.MAX_BYTES,
                { open(uri) }, cancelled, progress)
        }) { result = it }
    }

    private fun showProgress(sample: TransferProgress) {
        val total = sample.total ?: return
        progressText?.text = getString(R.string.transfer_known,getString(R.string.transfer_verify),
            android.text.format.Formatter.formatFileSize(this,sample.bytes),
            android.text.format.Formatter.formatFileSize(this,total))
        progressBar?.apply {
            isIndeterminate = false
            progress = sample.percent ?: 0
        }
    }

    private fun <T> dispatch(entered: CharArray?,
                             action: (() -> Boolean, (TransferProgress) -> Unit) -> T,
                             accept: (T) -> Unit) {
        val token = AtomicBoolean(false)
        job = token
        notice = R.string.vault_inspect_working
        render()
        try {
            worker.execute {
                val queued = AtomicBoolean(false)
                val latest = AtomicReference<TransferProgress?>(null)
                val sampler = TransferSampler(SystemClock::elapsedRealtime) { sample ->
                    latest.set(sample)
                    if (queued.compareAndSet(false,true)) runOnUiThread {
                        queued.set(false)
                        val current = latest.getAndSet(null) ?: return@runOnUiThread
                        if (active && job === token && !token.get()) showProgress(current)
                    }
                }
                val observed = try { action(token::get,sampler::accept) }
                catch (_: Exception) { null }
                finally { entered?.fill('\u0000') }
                runOnUiThread {
                    if (!active || job !== token) return@runOnUiThread
                    job = null
                    notice = when {
                        token.get() -> R.string.vault_inspect_stopped
                        observed == null -> R.string.vault_inspect_failed
                        else -> null
                    }
                    if (!token.get() && observed != null) accept(observed)
                    render()
                }
            }
        } catch (_: RejectedExecutionException) {
            entered?.fill('\u0000')
            job = null
            notice = R.string.vault_inspect_busy
            render()
        }
    }

    private fun render() {
        code?.text?.clear()
        code = null
        progressText = null
        progressBar = null
        screen = Any()
        val identity = screen
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            setOnApplyWindowInsetsListener { view, insets ->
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
                setOnClickListener { if (active && screen === identity) action() }
            })
        }
        line(getString(R.string.vault_inspect_title))
        line(getString(R.string.vault_inspect_notice))
        button(R.string.vault_inspect_choose, job == null && !picker) { pick() }
        val p = preview
        val uri = selected
        if (p != null && uri != null) {
            line(getString(R.string.vault_inspect_identity, p.manifest.vault.toString(),
                p.manifest.generation.toString(), p.manifest.sequence.toString(),
                p.manifest.id.toString(), p.recovery.id.toString()))
            if (job == null) {
                val field = EditText(this).apply {
                    hint = getString(R.string.vault_inspect_code)
                    isSaveEnabled = false
                    setSingleLine(true)
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                    imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                    filters = arrayOf(InputFilter.LengthFilter(VaultRecoveryCode.LENGTH))
                    importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                    setLongClickable(false)
                    setTextIsSelectable(false)
                }
                code = field
                column.addView(field)
                button(R.string.vault_inspect_verify, true) {
                    val entered = CharArray(field.length()) { field.text[it] }
                    field.text.clear()
                    verify(uri, p, entered)
                }
            }
        }
        result?.let { line(getString(R.string.vault_inspect_result, it.objects,
            android.text.format.Formatter.formatFileSize(this,it.checkedBytes),
            android.text.format.Formatter.formatFileSize(this,it.declaredPlaintextBytes))) }
        notice?.let { line(getString(it)) }
        job?.let { running ->
            if (!running.get()) {
                progressText = TextView(this).apply {
                    isSaveEnabled = false
                }.also { column.addView(it) }
                progressBar = ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
                    isSaveEnabled = false
                    isIndeterminate = true
                    max = 100
                }.also { column.addView(it) }
                line(getString(R.string.vault_inspect_progress_notice))
            }
            button(R.string.vault_inspect_stop,!running.get()) {
                if (job === running && running.compareAndSet(false,true)) {
                    notice = R.string.vault_inspect_stopping
                    render()
                }
            }
        }
        button(android.R.string.cancel, true) { finish() }
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(column) })
    }
}
