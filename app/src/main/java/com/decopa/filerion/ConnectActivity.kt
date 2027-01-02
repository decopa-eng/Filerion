package com.decopa.filerion

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import android.text.InputFilter
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.inputmethod.EditorInfo
import android.widget.ScrollView
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.decopa.filerion.core.*
import com.decopa.filerion.storage.AppCopyWorkspace
import com.decopa.filerion.storage.AppSensitiveSessions
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Explicit, read-only Connect screen. No automatic reconnection, persistence,
 * external publication or background transfer. Candidate network permission
 * is supplied only by the isolated CI packaging experiment.
 */
internal class ConnectActivity : Activity() {
    companion object {
        // No queued secret-bearing jobs and no overlap across Activity recreation.
        private val worker = ThreadPoolExecutor(0,1,20L,TimeUnit.SECONDS,SynchronousQueue<Runnable>())
    }
    private var session: DavSession? = null
    private var preparing = false
    private var active = false
    private var dialog: AlertDialog? = null
    private var notice: Int? = null
    // Only an exact delivered private-stage receipt can identify a successful
    // recovery handoff. This is a display hint, never an export authority.
    private var recoveryId: java.util.UUID? = null
    private var screen = Any()
    private val uiHandler = Handler(Looper.getMainLooper())
    private var progressPoll: Runnable? = null
    private val globalRevoke: () -> Unit = {
        retireScreen()
        finish()
    }

    private fun retireScreen() {
        active = false
        recoveryId = null
        preparing = false
        stopProgress()
        screen = Any()
        session?.close()
        session = null
        dialog?.dismiss()
        dialog = null
    }

    private fun stopProgress() {
        progressPoll?.let { uiHandler.removeCallbacks(it) }
        progressPoll = null
    }

    private fun watchProgress(owner: DavSession, identity: Any, label: TextView) {
        val poll = object : Runnable {
            override fun run() {
                if (!active || session !== owner || screen !== identity) return
                if (!owner.admitted) {
                    renderSession()
                    return
                }
                if (!owner.busy || owner.cancelling) return
                val sample = owner.progress
                if (sample != null) {
                    val phase = getString(if (sample.pass == TransferPass.COPY) R.string.transfer_copy else R.string.transfer_verify)
                    val bytes = Formatter.formatFileSize(this@ConnectActivity,sample.bytes)
                    val total = sample.total
                    val next = if (total == null) getString(R.string.transfer_unknown,phase,bytes)
                        else getString(R.string.transfer_known,phase,bytes,Formatter.formatFileSize(this@ConnectActivity,total))
                    if (label.text.toString() != next) label.text = next
                    label.visibility = View.VISIBLE
                }
                uiHandler.postDelayed(this,250L)
            }
        }
        progressPoll = poll
        poll.run()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (!AppSensitiveSessions.canEnter(applicationContext)) {
            finish()
            return
        }
        AppSensitiveSessions.add(globalRevoke)
        active = true
        renderForm()
    }

    private fun column(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        isSaveEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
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
    private fun field(hintId: Int, limit: Int, type: Int) = EditText(this).apply {
        hint = getString(hintId)
        isSaveEnabled = false
        setSingleLine(true)
        inputType = type
        imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        filters = arrayOf(InputFilter.LengthFilter(limit))
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        if (type and InputType.TYPE_MASK_VARIATION == InputType.TYPE_TEXT_VARIATION_PASSWORD) {
            setLongClickable(false)
            setTextIsSelectable(false)
            transformationMethod = PasswordTransformationMethod.getInstance()
        }
    }
    private fun line(parent: LinearLayout, value: CharSequence) {
        parent.addView(TextView(this).apply { text = value; textSize = 16f })
    }
    private fun button(parent: LinearLayout, label: Int, enabled: Boolean = true, action: () -> Unit) {
        val identity = screen
        parent.addView(Button(this).apply {
            text = getString(label)
            isEnabled = enabled
            setOnClickListener { if (active && screen === identity) action() }
        })
    }
    private var permissionPending = false
    private var permissionReturned = false

    private fun hasNetwork() = LocalNetworkAccess.candidate(this)

    @Suppress("DEPRECATION")
    private fun requestLocalAccess() {
        if (!active || preparing || session != null || permissionPending ||
            !LocalNetworkAccess.needsRequest(this)) return
        permissionPending = true
        try { requestPermissions(arrayOf(LocalNetworkAccess.PERMISSION),LocalNetworkAccess.REQUEST) }
        catch (_: Exception) {
            permissionPending = false
            notice = R.string.connect_local_permission_denied
            renderForm()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>,
                                            grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if (requestCode != LocalNetworkAccess.REQUEST || !permissionPending) return
        permissionPending = false
        permissionReturned = true
        if (active) completePermissionRequest()
    }

    private fun completePermissionRequest() {
        permissionReturned = false
        notice = if (LocalNetworkAccess.granted(this)) R.string.connect_local_permission_granted
            else R.string.connect_local_permission_denied
        renderForm()
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || !AppSensitiveSessions.canEnter(applicationContext)) {
            retireScreen()
            finish()
            return
        }
        active = true
        if (permissionReturned) completePermissionRequest()
    }

    private fun renderForm() {
        stopProgress()
        screen = Any()
        val root = column()
        line(root,getString(R.string.connect_title))
        line(root,getString(R.string.connect_notice))
        if (!hasNetwork()) line(root,getString(R.string.connect_offline))
        else if (LocalNetworkAccess.needsRequest(this)) {
            line(root,getString(R.string.connect_local_permission_notice))
            button(root,R.string.connect_local_permission,!preparing && !permissionPending) { requestLocalAccess() }
        }
        val origin = field(R.string.connect_origin,512,InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val folder = field(R.string.connect_folder,8192,InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        folder.setText("/")
        val basic = CheckBox(this).apply { text = getString(R.string.connect_basic); isSaveEnabled = false }
        root.addView(origin)
        root.addView(folder)
        root.addView(basic)
        notice?.let { line(root,getString(it)) }
        button(root,R.string.connect_profile_import,!preparing && !permissionPending) {
            importProfile(origin,folder,basic)
        }
        button(root,R.string.connect_profile_export,!preparing && !permissionPending) {
            val spec = DavConnectionSpec.create(origin.text.toString(),folder.text.toString(),
                if (basic.isChecked) DavAuthMode.BASIC else DavAuthMode.ANONYMOUS)
            if (spec == null) {
                origin.error = getString(R.string.connect_invalid)
                return@button
            }
            val payload = DavPortableProfile.encode(spec)
            showDialog(getString(R.string.connect_profile_export),
                getString(R.string.connect_profile_share_review,payload)) {
                try {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT,payload)
                    },getString(R.string.connect_profile_export)))
                } catch (_: Exception) {
                    notice = R.string.connect_failed
                    renderForm()
                }
            }
        }
        button(root,R.string.connect_validate,!preparing) {
            val spec = DavConnectionSpec.create(origin.text.toString(),folder.text.toString(),
                if (basic.isChecked) DavAuthMode.BASIC else DavAuthMode.ANONYMOUS)
            if (spec == null) { origin.error = getString(R.string.connect_invalid); return@button }
            if (!hasNetwork()) {
                showDialog(getString(R.string.connect_offline),spec.rootUri.toASCIIString(),null)
            } else if (!LocalNetworkAccess.granted(this)) {
                notice = R.string.connect_local_permission_denied
                renderForm()
            } else {
                showDialog(getString(R.string.connect_title),
                    getString(R.string.connect_confirm,spec.rootUri.toASCIIString()),{ prepare(spec) })
            }
        }
        button(root,R.string.peer_transfer_title,!preparing) {
            startActivity(Intent(this,PeerTransferActivity::class.java))
        }
        button(root,R.string.peer_pairing_title,!preparing) {
            startActivity(Intent(this,PeerPairingActivity::class.java))
        }
        button(root,R.string.connect_close) { finish() }
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(root) })
    }

    private fun importProfile(origin: EditText,folder: EditText,basic: CheckBox) {
        val identity = screen
        var oversized = false
        val input = EditText(this).apply {
            hint = getString(R.string.connect_profile_paste)
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            maxLines = 8
            filters = arrayOf(InputFilter { _,start,end,dest,dstart,dend ->
                oversized = dest.length.toLong() - (dend-dstart) + (end-start) > DavPortableProfile.MAX_CHARS
                if (oversized) {
                    error = getString(R.string.connect_profile_invalid)
                    ""
                } else null
            })
        }
        val d = AlertDialog.Builder(this).setTitle(R.string.connect_profile_import)
            .setMessage(R.string.connect_profile_import_review).setView(input)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.connect_continue,null).create()
        dialog = d
        d.setOnDismissListener {
            input.text.clear()
            if (dialog === d) dialog = null
        }
        d.show()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (!active || screen !== identity || dialog !== d || preparing) return@setOnClickListener
            val spec = if (oversized) null else DavPortableProfile.decode(input.text.toString())
            if (spec == null) {
                input.error = getString(R.string.connect_profile_invalid)
                return@setOnClickListener
            }
            // Only editable form fields change. No permission request, session,
            // credential, trust reference or network call is initiated by import.
            origin.setText(DavPortableProfile.origin(spec))
            folder.setText(DavPortableProfile.folder(spec))
            basic.isChecked = spec.authMode == DavAuthMode.BASIC
            origin.error = null
            d.dismiss()
        }
    }

    private fun showDialog(title: String, message: String, proceed: (() -> Unit)?) {
        val identity = screen
        val builder = AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setNegativeButton(android.R.string.cancel,null)
        if (proceed != null) builder.setPositiveButton(R.string.connect_continue,null)
        val d = builder.create()
        dialog = d
        d.setOnDismissListener { if (dialog === d) dialog = null }
        d.show()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (proceed != null) d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (!active || screen !== identity || dialog !== d) return@setOnClickListener
            d.dismiss()
            proceed()
        }
    }

    private fun prepare(spec: DavConnectionSpec) {
        if (!active || !LocalNetworkAccess.granted(this) || preparing || session != null) return
        val grant = AppSensitiveSessions.epoch.capture() ?: return
        preparing = true
        notice = R.string.connect_working
        renderForm()
        val identity = screen
        val context = applicationContext
        val live = { AppSensitiveSessions.epoch.current(grant) && LocalNetworkAccess.granted(context) }
        try {
            worker.execute {
                val pair = try {
                    val transport = PlatformDavTransport()
                    DavFolderClient(transport) to DavFileImporter(transport,AppCopyWorkspace.get(applicationContext))
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || screen !== identity || !preparing) return@runOnUiThread
                    preparing = false
                    if (pair == null || !live()) {
                        notice = R.string.connect_failed
                        renderForm()
                    } else {
                        session = DavSession.start(spec,pair.first,pair.second,live)
                        if (session == null) {
                            notice = R.string.connect_failed
                            renderForm()
                        } else {
                            notice = null
                            renderSession()
                        }
                        // User explicitly starts the first request with Refresh. Do not
                        // race the worker's return to its synchronous handoff queue.
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            preparing = false
            notice = R.string.connect_busy
            renderForm()
        }
    }

    private fun request(work: DavSession.Work) {
        val owner = session ?: return
        recoveryId = null
        if (notice == R.string.connect_staged) notice = null
        if (!owner.admitted) {
            owner.abandon(work)
            renderSession()
            return
        }
        renderSession()
        if (!active || session !== owner || !owner.admitted) {
            owner.abandon(work)
            if (active && session === owner) renderSession()
            return
        }
        if (work.authMode == DavAuthMode.ANONYMOUS) {
            dispatch(owner,work,null,null)
            return
        }
        val inputs = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        val user = field(R.string.connect_user,128,InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        val pass = field(R.string.connect_password,512,InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        line(inputs,work.target.toASCIIString())
        inputs.addView(user)
        inputs.addView(pass)
        fun clearFields() { user.text.clear(); pass.text.clear() }
        var submitted = false
        val d = AlertDialog.Builder(this).setTitle(R.string.connect_basic).setView(inputs)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.connect_continue) { _,_ ->
                if (active && session === owner && owner.admitted && !owner.cancelling) {
                    val u = CharArray(user.length()) { user.text[it] }
                    val p = CharArray(pass.length()) { pass.text[it] }
                    clearFields()
                    submitted = true
                    dispatch(owner,work,u,p)
                }
            }.create()
        // Every dismissal that does not dispatch releases the never-started ticket.
        // Do not abandon a submitted ticket while its worker is being scheduled.
        d.setOnDismissListener {
            clearFields()
            if (dialog === d) dialog = null
            if (!submitted) {
                owner.abandon(work)
                if (active && session === owner) renderSession()
            }
        }
        dialog = d
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        d.show()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun dispatch(owner: DavSession, work: DavSession.Work, user: CharArray?, pass: CharArray?) {
        fun wipe() { user?.fill('\u0000'); pass?.fill('\u0000') }
        if (!active || session !== owner || !owner.admitted) {
            wipe(); owner.abandon(work); if (active) renderSession(); return
        }
        notice = R.string.connect_working
        renderSession()
        try {
            worker.execute {
                try {
                    if (user != null && pass != null) work.runBasic(user,pass) else work.run()
                } finally { wipe() }
                runOnUiThread {
                    if (!active || session !== owner) return@runOnUiThread
                    val done = owner.finish(work) ?: return@runOnUiThread
                    recoveryId = if (done.status == DavSession.Status.STAGED)
                        done.receipt?.operationId?.takeIf { it == done.operationId }
                    else null
                    notice = when (done.status) {
                        DavSession.Status.LISTED -> null
                        DavSession.Status.STAGED -> if (recoveryId != null) R.string.connect_staged
                            else R.string.connect_failed
                        DavSession.Status.FAILED -> R.string.connect_failed
                        DavSession.Status.CANCELLED -> R.string.connect_cancelled
                    }
                    renderSession()
                }
            }
        } catch (_: RejectedExecutionException) {
            wipe(); owner.abandon(work); notice = R.string.connect_busy; renderSession()
        }
    }

    private fun renderSession() {
        stopProgress()
        val owner = session ?: return
        if (!owner.admitted) {
            recoveryId = null
            owner.close()
            session = null
            dialog?.dismiss()
            dialog = null
            notice = R.string.connect_failed
            renderForm()
            return
        }
        screen = Any()
        val identity = screen
        val root = column()
        line(root,getString(R.string.connect_title))
        notice?.let {
            val id = recoveryId
            line(root,if (it == R.string.connect_staged && id != null)
                getString(R.string.connect_recovery_id,id.toString()) else getString(it))
        }
        button(root,R.string.refresh,!owner.busy) { owner.refresh()?.let { request(it) } }
        button(root,R.string.parent_folder,!owner.busy && owner.depth>0) { owner.up()?.let { request(it) } }
        button(root,R.string.cancel_read,owner.busy && !owner.cancelling) {
            owner.cancel()
            notice = R.string.connect_cancelling
            renderSession()
        }
        button(root,R.string.connect_close) { finish() }
        val progressLabel = TextView(this).apply {
            textSize = 16f
            visibility = View.GONE
        }
        root.addView(progressLabel)
        val view = owner.current
        if (view != null) {
            line(root,"/"+view.path.joinToString("/") { DisplayLabel.safe(it) })
            if (!view.listing.complete) line(root,getString(R.string.connect_partial,view.listing.failed))
            val rows = view.listing.entries
            val labels = rows.map { row ->
                val name = DisplayLabel.safe(row.name)
                if (row.collection) getString(R.string.connect_dir,name)
                else getString(R.string.connect_file,name,row.bytes?.toString() ?: getString(R.string.connect_unknown))
            }
            root.addView(ListView(this).apply {
                adapter = ArrayAdapter(this@ConnectActivity,android.R.layout.simple_list_item_1,labels)
                setOnItemClickListener { _,_,position,_ ->
                    if (active && screen === identity && session === owner && !owner.busy) {
                        val row = rows.getOrNull(position) ?: return@setOnItemClickListener
                        if (!view.listing.complete) {
                            notice = R.string.connect_partial_blocked
                            renderSession()
                            return@setOnItemClickListener
                        }
                        if (row.collection) owner.enter(view,row)?.let { request(it) }
                        else if (owner.canStage(view,row)) {
                            showDialog(getString(R.string.connect_copy),
                                getString(R.string.connect_copy_confirm,DisplayLabel.safe(row.name)),{
                                    if (session === owner) owner.stage(view,row)?.let { request(it) }
                                })
                        } else {
                            notice = if (!DavEntityTag.strong(row.strongTag)) R.string.connect_version_missing
                                else R.string.connect_unsupported
                            renderSession()
                        }
                    }
                }
            },LinearLayout.LayoutParams(-1,0,1f))
        }
        setContentView(root)
        if (owner.busy && !owner.cancelling) watchProgress(owner,identity,progressLabel)
    }

    override fun onPause() {
        retireScreen()
        if (!permissionPending) finish()
        super.onPause()
    }

    override fun onDestroy() {
        AppSensitiveSessions.remove(globalRevoke)
        retireScreen()
        super.onDestroy()
    }
}
