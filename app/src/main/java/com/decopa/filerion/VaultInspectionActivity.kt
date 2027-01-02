package com.decopa.filerion

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.CancellationSignal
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
import com.decopa.filerion.core.ForegroundDisclosure
import com.decopa.filerion.core.VaultRecoveryCode
import com.decopa.filerion.core.TransferProgress
import com.decopa.filerion.core.StagedCopy
import com.decopa.filerion.core.TransferSampler
import com.decopa.filerion.core.SinglePickerResult
import com.decopa.filerion.core.ExportRequestCodes
import com.decopa.filerion.storage.observedInputStream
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
        private const val NEXT_PICKER_CODE = "vault_next_picker_code"
        private const val MEMBER_PAGE = 16
        private val worker = ThreadPoolExecutor(0, 1, 20L, TimeUnit.SECONDS,
            SynchronousQueue<Runnable>())
        private val cancellationWorker = ThreadPoolExecutor(0, 1, 20L, TimeUnit.SECONDS,
            SynchronousQueue<Runnable>())
    }

    /** Terminal cooperative flag plus best-effort provider-open cancellation
     * off the main thread. No unbounded cancellation queue. */
    private class Job {
        private val cancelled = AtomicBoolean(false)
        val signal = CancellationSignal()

        fun stopped(): Boolean = cancelled.get()
        fun stop(): Boolean {
            if (!cancelled.compareAndSet(false,true)) return false
            try {
                cancellationWorker.execute {
                    try { signal.cancel() } catch (_: RuntimeException) {
                        // Cooperative cancellation remains terminal.
                    }
                }
            } catch (_: RejectedExecutionException) {
                // A previous provider may be blocking cancellation.
                // Keep the terminal flag; no automatic retry.
            }
            return true
        }
    }

    private var active = false
    private var hadWindowFocus = false
    private val disclosure = ForegroundDisclosure(SystemClock::elapsedRealtime)
    private var disclosureToken: ForegroundDisclosure.Token? = null
    private val disclosureHandler = Handler(Looper.getMainLooper())
    private var disclosureExpiry: Runnable? = null
    private var picker = false
    private var pickerCodes = ExportRequestCodes()
    private var returned: Uri? = null
    private var selected: Uri? = null
    private var preview: VaultBackupInspection.Preview? = null
    private var result: VaultBackupInspection.Result? = null
    private var memberPage: Int? = null
    private var job: Job? = null
    private var notice: Int? = null
    private var code: EditText? = null
    private var screen = Any()
    private var progressText: TextView? = null
    private var progressBar: ProgressBar? = null

    private val globalRevoke: () -> Unit = {
        active = false
        returned = null
        pickerCodes.clear()
        picker = false
        job?.stop()
        job = null
        code?.text?.clear()
        selected = null
        preview = null
        clearDisclosure()
        render()
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pickerCodes = ExportRequestCodes(savedInstanceState?.getInt(
            NEXT_PICKER_CODE,ExportRequestCodes.LAST+1) ?: ExportRequestCodes.FIRST)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (!com.decopa.filerion.storage.AppSensitiveSessions.canEnter(applicationContext)) {
            finish()
            return
        }
        com.decopa.filerion.storage.AppSensitiveSessions.add(globalRevoke)
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(NEXT_PICKER_CODE,pickerCodes.nextUnused)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || !com.decopa.filerion.storage.AppSensitiveSessions.canEnter(applicationContext)) {
            finish()
            return
        }
        active = true
        val uri = returned
        returned = null
        if (uri != null) inspect(uri) else render()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        val lost = hadWindowFocus && !hasFocus
        hadWindowFocus = hasFocus
        if (active && lost && !picker) {
            val interrupted = job != null
            val sensitive = (code?.length() ?: 0) > 0 || result != null
            job?.stop()
            job = null
            code?.text?.clear()
            selected = null
            preview = null
            clearDisclosure()
            if (interrupted || sensitive) notice = R.string.vault_inspect_display_locked
            render()
        } else if (active && hasFocus && result != null && !disclosure.permits(disclosureToken)) {
            clearDisclosure()
            notice = R.string.vault_inspect_display_expired
            render()
        }
    }

    private fun clearDisclosure() {
        disclosureExpiry?.let { disclosureHandler.removeCallbacks(it) }
        disclosureExpiry = null
        disclosure.revoke()
        disclosureToken = null
        result = null
        memberPage = null
    }

    private fun publishVerified(value: VaultBackupInspection.Result) {
        clearDisclosure()
        // No successful background delivery or a new lease while obscured.
        if (!active || !hasWindowFocus()) {
            notice = R.string.vault_inspect_display_locked
            return
        }
        val token = disclosure.issue()
        disclosureToken = token
        result = value
        val expiry = Runnable {
            if (disclosureToken === token) {
                clearDisclosure()
                notice = R.string.vault_inspect_display_expired
                if (active) render()
            }
        }
        disclosureExpiry = expiry
        if (!disclosureHandler.postDelayed(expiry,ForegroundDisclosure.WINDOW_MS)) {
            clearDisclosure()
            notice = R.string.vault_inspect_display_locked
        }
    }

    override fun onPause() {
        active = false
        hadWindowFocus = false
        clearDisclosure()
        job?.stop()
        job = null
        code?.text?.clear()
        selected = null
        preview = null
        result = null
        memberPage = null
        notice = null
        render()
        super.onPause()
    }

    override fun onDestroy() {
        com.decopa.filerion.storage.AppSensitiveSessions.remove(globalRevoke)
        clearDisclosure()
        returned = null
        pickerCodes.clear()
        picker = false
        job?.stop()
        code?.text?.clear()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun pick() {
        if (!active || picker || job != null) return
        val request = pickerCodes.allocate()
        if (request == null) {
            notice = R.string.vault_inspect_failed
            render()
            return
        }
        picker = true
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "*/*"
                addCategory(Intent.CATEGORY_OPENABLE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, request)
        } catch (_: Exception) {
            pickerCodes.clear()
            picker = false
            notice = R.string.vault_inspect_failed
            render()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (!picker || !pickerCodes.consume(requestCode)) return
        picker = false
        val clip = data?.clipData
        val uri = SinglePickerResult.resolve(data?.data,clip?.itemCount) { clip?.getItemAt(0)?.uri }
        if (resultCode == RESULT_OK && data != null && uri != null &&
            data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0 &&
            uri.scheme == "content" && !uri.authority.isNullOrBlank()) {
            if (active) inspect(uri) else returned = uri
        } else if (active) render()
    }

    private fun hasRead(uri: Uri): Boolean = try {
        uri.scheme == "content" && !uri.authority.isNullOrBlank() &&
            checkUriPermission(uri,Process.myPid(),Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
    } catch (_: RuntimeException) { false }

    private fun requireRead(uri: Uri) {
        if (!hasRead(uri)) throw SecurityException("Vault backup access denied")
    }

    private fun clearDenied() {
        clearDisclosure()
        selected = null
        preview = null
        result = null
        memberPage = null
        code?.text?.clear()
        notice = R.string.access_denied
    }

    private fun open(uri: Uri, work: Job): InputStream {
        if (work.stopped()) throw StagedCopy.Cancelled()
        requireRead(uri)
        if (!DocumentsContract.isDocumentUri(this,uri)) throw IOException("Read unavailable")
        if (work.stopped()) throw StagedCopy.Cancelled()
        val descriptor = contentResolver.openAssetFileDescriptor(uri,"r",work.signal)
            ?: throw IOException("Read unavailable")
        return descriptor.observedInputStream(VaultBackupInspection.MAX_BYTES,work::stopped)
    }

    private fun inspect(uri: Uri) {
        if (!active || job != null) return
        clearDisclosure()
        selected = null
        preview = null
        result = null
        memberPage = null
        dispatch(uri,null, { work, _ ->
            VaultBackupInspection.inspectScoped({ requireRead(uri) },{ open(uri,work) },work::stopped)
        }) {
            selected = uri
            preview = it
        }
    }

    private fun verify(uri: Uri, expected: VaultBackupInspection.Preview, entered: CharArray) {
        if (!active || job != null || selected != uri || preview != expected) {
            entered.fill('\u0000')
            return
        }
        if (!hasRead(uri)) {
            entered.fill('\u0000')
            clearDenied()
            render()
            return
        }
        clearDisclosure()
        dispatch(uri,entered, { work, progress ->
            VaultBackupInspection.verifyScoped(expected, entered, VaultBackupInspection.MAX_BYTES,
                { requireRead(uri) },{ open(uri,work) },work::stopped,progress)
        }) { publishVerified(it) }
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

    private fun <T> dispatch(uri: Uri,entered: CharArray?,
                             action: (Job, (TransferProgress) -> Unit) -> T,
                             accept: (T) -> Unit) {
        if (!hasRead(uri)) {
            entered?.fill('\u0000')
            clearDenied()
            render()
            return
        }
        val token = Job()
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
                        if (active && job === token && !token.stopped()) {
                            if (hasRead(uri)) showProgress(current)
                            else {
                                token.stop()
                                clearDenied()
                                render()
                            }
                        }
                    }
                }
                var denied = false
                val observed = try {
                    requireRead(uri)
                    val value = action(token,sampler::accept)
                    requireRead(uri)
                    value
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                finally { entered?.fill('\u0000') }
                runOnUiThread {
                    if (!active || job !== token) return@runOnUiThread
                    job = null
                    if (denied || notice == R.string.access_denied || !hasRead(uri)) {
                        clearDenied()
                        render()
                        return@runOnUiThread
                    }
                    notice = when {
                        token.stopped() -> R.string.vault_inspect_stopped
                        observed == null -> R.string.vault_inspect_failed
                        else -> null
                    }
                    if (!token.stopped() && observed != null) accept(observed)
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
        if (result != null && !disclosure.permits(disclosureToken)) {
            clearDisclosure()
            notice = R.string.vault_inspect_display_expired
        }
        if (selected?.let { !hasRead(it) } == true) {
            job?.stop()
            clearDenied()
        }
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
                setOnClickListener { if (active && hasWindowFocus() && screen === identity) action() }
            })
        }
        line(getString(R.string.vault_inspect_title))
        line(getString(R.string.vault_inspect_notice))
        line(getString(R.string.vault_inspect_display_notice))
        button(R.string.vault_inspect_choose, job == null && !picker) { pick() }
        val p = preview
        val uri = selected
        if (p != null && uri != null) {
            line(getString(if (result == null) R.string.vault_inspect_identity
                else R.string.vault_inspect_authenticated_identity, p.manifest.vault.toString(),
                p.manifest.generation.toString(), p.manifest.sequence.toString(),
                p.manifest.id.toString(), p.recovery.id.toString()))
            if (job == null) {
                val field = object : EditText(this) {
                    // Permit editing/paste, not app-mediated export via context
                    // actions (including dynamic process-text actions).
                    override fun onTextContextMenuItem(id: Int): Boolean =
                        when (id) {
                            android.R.id.paste,android.R.id.pasteAsPlainText,android.R.id.selectAll ->
                                super.onTextContextMenuItem(id)
                            else -> false
                        }
                }.apply {
                    hint = getString(R.string.vault_inspect_code)
                    isSaveEnabled = false
                    setSingleLine(true)
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                    imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                    filters = arrayOf(InputFilter.LengthFilter(VaultRecoveryCode.LENGTH))
                    importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                    if (android.os.Build.VERSION.SDK_INT >= 30) {
                        importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
                    }
                    setLongClickable(false)
                    setTextIsSelectable(false)
                    val noTextActions = object : android.view.ActionMode.Callback {
                        override fun onCreateActionMode(mode: android.view.ActionMode,menu: android.view.Menu) = false
                        override fun onPrepareActionMode(mode: android.view.ActionMode,menu: android.view.Menu) = false
                        override fun onActionItemClicked(mode: android.view.ActionMode,item: android.view.MenuItem) = false
                        override fun onDestroyActionMode(mode: android.view.ActionMode) {}
                    }
                    customSelectionActionModeCallback = noTextActions
                    customInsertionActionModeCallback = noTextActions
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
        result?.let { checked ->
            line(getString(R.string.vault_inspect_result, checked.objects,
                android.text.format.Formatter.formatFileSize(this,checked.checkedBytes),
                android.text.format.Formatter.formatFileSize(this,checked.declaredPlaintextBytes)))
            line(getString(R.string.vault_inspect_backup_digest,checked.backupSha256))
            val page = memberPage
            val pages = (checked.members.size+MEMBER_PAGE-1)/MEMBER_PAGE
            if (pages > 0) {
                button(if (page == null) R.string.vault_inspect_members_show
                    else R.string.vault_inspect_members_hide,job == null && !picker) {
                    memberPage = if (page == null) 0 else null
                    render()
                }
                if (page != null && page in 0 until pages) {
                    line(getString(R.string.vault_inspect_members_page,page+1,pages))
                    for (member in checked.members.drop(page*MEMBER_PAGE).take(MEMBER_PAGE)) {
                        line(getString(R.string.vault_inspect_member,member.id.toString(),
                            member.revision,
                            android.text.format.Formatter.formatFileSize(this,member.plaintextBytes),
                            android.text.format.Formatter.formatFileSize(this,member.ciphertextBytes)))
                    }
                    button(R.string.vault_inspect_members_previous,page>0 && job == null && !picker) {
                        memberPage = page-1
                        render()
                    }
                    button(R.string.vault_inspect_members_next,page+1<pages && job == null && !picker) {
                        memberPage = page+1
                        render()
                    }
                }
            }
        }
        notice?.let { line(getString(it)) }
        job?.let { running ->
            if (!running.stopped()) {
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
            button(R.string.vault_inspect_stop,!running.stopped()) {
                if (job === running && running.stop()) {
                    notice = R.string.vault_inspect_stopping
                    render()
                }
            }
        }
        button(android.R.string.cancel, true) { finish() }
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(column) })
    }
}
