package com.decopa.filerion

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.DocumentsContract
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.decopa.filerion.core.*
import com.decopa.filerion.storage.AppCopyWorkspace
import com.decopa.filerion.storage.AppSensitiveSessions
import java.io.IOException
import java.nio.CharBuffer
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Candidate-only foreground browser. Each operation requires a new SAF key
 * selection and optional passphrase; no saved grant or imported key file. */
internal class SftpCandidateActivity : Activity() {
    companion object {
        private const val PICK_KEY = 7301
        private val worker = ThreadPoolExecutor(0,1,20L,TimeUnit.SECONDS,SynchronousQueue<Runnable>())
        private val cancelWorker = ThreadPoolExecutor(0,1,20L,TimeUnit.SECONDS,SynchronousQueue<Runnable>())
    }
    @Volatile private var active = false
    @Volatile private var grant: SensitiveSessionEpoch.Token? = null
    private val globalRevoke: () -> Unit = {
        retire()
        finish()
    }

    private fun retire() {
        active=false
        grant=null
        screen=Any()
        stopWork()
        browser?.close()
        transport?.close()
        browser=null; transport=null; pending=null; selectedKey=null
        running=false; pickerOpen=false; pickerReturned=false
        permissionPending=false; permissionReturned=false
        secret?.text?.clear()
        secret=null
        dialog?.dismiss(); dialog=null
    }
    private var screen = Any()
    private var permissionPending = false
    private var permissionReturned = false
    private var browser: SftpBrowserSession? = null
    private var transport: JschLanTransport? = null
    private var pending: SftpBrowserSession.Work? = null
    private var pickerOpen = false
    private var selectedKey: Uri? = null
    private var pickerReturned = false
    private var running = false
    private var signal: CancellationSignal? = null
    private var dialog: AlertDialog? = null
    private var secret: EditText? = null
    private var notice: String? = null

    private fun permitted() = grant?.let { AppSensitiveSessions.epoch.current(it) } == true &&
        packageName == "com.decopa.filerion.sftptest" &&
        checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED &&
        (android.os.Build.VERSION.SDK_INT < 37 ||
            checkSelfPermission(LocalNetworkAccess.PERMISSION) == PackageManager.PERMISSION_GRANTED)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (!AppSensitiveSessions.canEnter(applicationContext)) { finish(); return }
        grant=AppSensitiveSessions.epoch.capture()
        if (grant==null) { finish(); return }
        AppSensitiveSessions.add(globalRevoke)
        active = true
        render()
    }
    override fun onResume() {
        super.onResume()
        if (isFinishing || !AppSensitiveSessions.canEnter(applicationContext) ||
            grant?.let { AppSensitiveSessions.epoch.current(it) } != true ||
            browser?.admitted == false) {
            retire(); finish(); return
        }
        active = true
        if (permissionReturned) {
            permissionReturned=false
            notice=getString(if (permitted()) R.string.connect_local_permission_granted
                else R.string.connect_local_permission_denied)
            render()
        }
        if (pickerReturned) {
            pickerReturned=false
            processKeyResult()
        }
    }

    @Suppress("DEPRECATION")
    private fun requestLocal() {
        if (!active || permissionPending || android.os.Build.VERSION.SDK_INT<37 ||
            packageName!="com.decopa.filerion.sftptest") return
        permissionPending=true
        try { requestPermissions(arrayOf(LocalNetworkAccess.PERMISSION),LocalNetworkAccess.REQUEST) }
        catch (_: Exception) {
            permissionPending=false
            notice=getString(R.string.connect_local_permission_denied); render()
        }
    }
    override fun onRequestPermissionsResult(requestCode: Int,permissions: Array<out String>,grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if (requestCode!=LocalNetworkAccess.REQUEST || !permissionPending) return
        permissionPending=false
        permissionReturned=true
        if (active) {
            permissionReturned=false
            notice=getString(if (permitted()) R.string.connect_local_permission_granted
                else R.string.connect_local_permission_denied)
            render()
        }
    }

    private fun confirm(message: String,action: ()->Unit) {
        val owner=screen
        dialog=AlertDialog.Builder(this).setTitle(R.string.sftp_candidate_title)
            .setMessage(message).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.connect_continue) { _,_ ->
                if (active && screen===owner && permitted()) action()
            }.create().also { it.show() }
    }

    @Suppress("DEPRECATION")
    private fun chooseKey(work: SftpBrowserSession.Work?) {
        val owner=browser ?: return
        if (work==null) return
        if (!active || !permitted() || !owner.admitted || pending!=null || running || pickerOpen) {
            owner.abandon(work); return
        }
        pending=work
        pickerOpen=true
        notice=getString(R.string.sftp_candidate_key)
        render()
        if (!active || browser!==owner || pending!==work || !owner.admitted) {
            owner.abandon(work)
            pickerOpen=false
            return
        }
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type="*/*"
                flags=Intent.FLAG_GRANT_READ_URI_PERMISSION
            },PICK_KEY)
        } catch (_: Exception) {
            pickerOpen=false
            abandon()
        }
    }

    @Deprecated("Platform document picker bridge")
    override fun onActivityResult(requestCode: Int,resultCode: Int,data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode!=PICK_KEY || !pickerOpen || pending==null) return
        pickerOpen=false
        val uri=data?.data
        selectedKey=if (resultCode==RESULT_OK && data!=null && uri!=null &&
            (data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0 &&
            uri.scheme=="content" && data.clipData==null) uri else null
        pickerReturned=true
        if (active) {
            pickerReturned=false
            processKeyResult()
        }
    }

    private fun abandon() {
        pending?.let { browser?.abandon(it) }
        pending=null; selectedKey=null
        notice=getString(R.string.connect_cancelled)
        render()
    }

    private fun processKeyResult() {
        val uri=selectedKey
        selectedKey=null
        val work=pending
        if (!active || !permitted() || browser?.admitted!=true || uri==null || work==null || work.cancelled) { abandon(); return }
        val input=EditText(this).apply {
            hint=getString(R.string.sftp_candidate_phrase)
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled=false
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters=arrayOf(InputFilter.LengthFilter(1025))
            setSingleLine(true); setLongClickable(false); setTextIsSelectable(false)
        }
        secret=input
        var dispatched=false
        dialog=AlertDialog.Builder(this).setTitle(R.string.sftp_candidate_phrase)
            .setMessage(R.string.sftp_candidate_phrase_notice).setView(input)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.connect_continue) { _,_ ->
                val chars=CharArray(input.text.length)
                for (i in chars.indices) chars[i]=input.text[i]
                input.text.clear()
                val bytes=try {
                    val encoded=Charsets.UTF_8.newEncoder().encode(CharBuffer.wrap(chars))
                    try { ByteArray(encoded.remaining()).also { encoded.get(it) } }
                    finally { if (encoded.hasArray()) encoded.array().fill(0) }
                } catch (_: Exception) { null }
                finally { chars.fill('\u0000') }
                if (bytes==null || bytes.size>1024 || !active || !permitted() ||
                    browser?.admitted!=true || pending!==work || work.cancelled) {
                    bytes?.fill(0)
                } else {
                    dispatched=true
                    dispatch(work,uri,bytes)
                }
            }.create().also { d ->
                d.setOnDismissListener {
                    input.text.clear()
                    if (secret===input) secret=null
                    if (!dispatched && active && pending===work) abandon()
                }
                d.show()
            }
    }

    private fun readKey(uri: Uri,cancellation: CancellationSignal,work: SftpBrowserSession.Work): ByteArray {
        fun check() {
            cancellation.throwIfCanceled()
            if (work.cancelled || !permitted() || Thread.currentThread().isInterrupted)
                throw IOException("SSH key read cancelled")
            if (checkUriPermission(uri,Process.myPid(),Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)
                !=PackageManager.PERMISSION_GRANTED) throw IOException("Missing key grant")
        }
        val authority=uri.authority ?: throw IOException("Invalid key document")
        if (!DocumentsContract.isDocumentUri(this,uri) || DocumentsContract.isTreeUri(uri))
            throw IOException("Invalid key document")
        val id=DocumentsContract.getDocumentId(uri)
        if (id.isBlank() || id.length>4096 || uri!=DocumentsContract.buildDocumentUri(authority,id))
            throw IOException("Invalid key identity")
        val buffer=ByteArray(JschLanTransport.MAX_KEY_BYTES+1)
        try {
            check()
            val fd=contentResolver.openFileDescriptor(uri,"r",cancellation) ?: throw IOException("Missing key")
            var size=0
            ParcelFileDescriptor.AutoCloseInputStream(fd).use { input ->
                while (size<buffer.size) {
                    check()
                    val n=input.read(buffer,size,buffer.size-size)
                    if (n==-1) break
                    if (n<=0 || n>buffer.size-size) throw IOException("Invalid key stream")
                    size+=n
                }
            }
            check()
            if (size !in 1..JschLanTransport.MAX_KEY_BYTES) throw IOException("Key exceeds bound")
            return buffer.copyOf(size)
        } finally { buffer.fill(0) }
    }

    private fun dispatch(work: SftpBrowserSession.Work,uri: Uri,phrase: ByteArray) {
        val owner=browser
        val adapter=transport
        if (!active || owner==null || adapter==null || pending!==work || running || !permitted() ||
            !owner.admitted || work.cancelled) {
            phrase.fill(0); abandon(); return
        }
        running=true
        val cancellation=CancellationSignal()
        signal=cancellation
        notice=getString(R.string.connect_working)
        render()
        if (!active || browser!==owner || pending!==work || !owner.admitted) {
            phrase.fill(0); owner.abandon(work); return
        }
        try {
            worker.execute {
                var ran=false
                var key: ByteArray?=null
                try {
                    val owned=readKey(uri,cancellation,work)
                    key=owned
                    ran=adapter.execute(work,owned,phrase)
                } catch (_: Exception) {
                    // Errors are intentionally sanitized; no key or path logging.
                } finally { key?.fill(0); phrase.fill(0) }
                runOnUiThread {
                    if (!active || browser!==owner || pending!==work) return@runOnUiThread
                    pending=null; running=false; signal=null
                    val userCancelled=work.cancelled
                    val completed=if (ran) owner.finish(work) else owner.abandon(work)
                    notice=when (completed?.status) {
                        SftpBrowserSession.Status.LISTED -> null
                        SftpBrowserSession.Status.STAGED -> getString(R.string.connect_staged)+"\n"+completed.operationId
                        SftpBrowserSession.Status.CANCELLED -> getString(R.string.connect_cancelled)
                        else -> getString(R.string.sftp_candidate_failed)
                    }
                    if (!ran && !userCancelled) notice=getString(R.string.sftp_candidate_failed)
                    render()
                }
            }
        } catch (_: RejectedExecutionException) {
            phrase.fill(0); running=false; signal=null
            abandon(); notice=getString(R.string.connect_busy); render()
        }
    }

    private fun prepare(adapter: JschLanTransport) {
        if (!active || running || browser!=null || !permitted()) return
        running=true
        notice=getString(R.string.connect_working)
        render()
        try {
            worker.execute {
                val prepared=try {
                    SftpBrowserSession(SftpReadOnly(adapter.approvedSpec,adapter,
                        AppCopyWorkspace.get(applicationContext))) {
                        permitted() && adapter.keyCurrent()
                    }
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || isFinishing) {
                        prepared?.close()
                        adapter.close()
                        return@runOnUiThread
                    }
                    running=false
                    if (prepared==null || !permitted() || !prepared.admitted) {
                        prepared?.close()
                        adapter.close()
                        notice=getString(R.string.sftp_candidate_failed)
                        render()
                    } else {
                        transport=adapter
                        browser=prepared
                        chooseKey(prepared.refresh())
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            running=false
            adapter.close()
            notice=getString(R.string.connect_busy)
            render()
        }
    }

    private fun stopWork() {
        browser?.cancel()
        signal?.let { c ->
            try { cancelWorker.execute { c.cancel() } } catch (_: RejectedExecutionException) {}
        }
    }

    private fun render() {
        if (!active) return
        if (browser?.admitted == false) {
            retire(); finish(); return
        }
        screen=Any()
        val owner=screen
        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            isSaveEnabled=false
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            val pad=(16*resources.displayMetrics.density).toInt()
            setOnApplyWindowInsetsListener { view,insets ->
                if (android.os.Build.VERSION.SDK_INT>=30) {
                    val bars=insets.getInsets(android.view.WindowInsets.Type.systemBars() or
                        android.view.WindowInsets.Type.displayCutout())
                    view.setPadding(bars.left+pad,bars.top+pad,bars.right+pad,bars.bottom+pad)
                } else {
                    @Suppress("DEPRECATION")
                    view.setPadding(insets.systemWindowInsetLeft+pad,insets.systemWindowInsetTop+pad,
                        insets.systemWindowInsetRight+pad,insets.systemWindowInsetBottom+pad)
                }
                insets
            }
        }
        fun line(value: String) { root.addView(TextView(this).apply { text=value; textSize=16f }) }
        fun button(label: Int,enabled: Boolean=true,action: ()->Unit) {
            root.addView(Button(this).apply {
                text=getString(label); isEnabled=enabled
                setOnClickListener { if (active && screen===owner) action() }
            })
        }
        fun field(label: Int,limit: Int,initial: String="")=EditText(this).apply {
            hint=getString(label); setText(initial); isSaveEnabled=false; setSingleLine(true)
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters=arrayOf(InputFilter.LengthFilter(limit+1))
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            root.addView(this)
        }
        line(getString(R.string.sftp_candidate_title))
        line(getString(R.string.sftp_candidate_notice))
        notice?.let { line(it) }
        val current=browser
        if (!permitted()) {
            line(getString(R.string.connect_local_permission_notice))
            button(R.string.connect_local_permission,!permissionPending) { requestLocal() }
        } else if (current==null && running) {
            line(getString(R.string.connect_working))
        } else if (current==null) {
            val origin=field(R.string.sftp_candidate_origin,512)
            val account=field(R.string.sftp_candidate_account,128)
            val folder=field(R.string.connect_folder,8192,"/")
            val pin=field(R.string.sftp_candidate_pin,50)
            button(R.string.connect_validate) {
                val adapter=JschLanTransport.create(origin.text.toString(),account.text.toString(),
                    folder.text.toString(),pin.text.toString()) { active && permitted() }
                if (adapter==null) { pin.error=getString(R.string.connect_invalid); return@button }
                val spec=adapter.approvedSpec
                val detail="sftp://"+spec.host+":"+spec.port+"\n"+spec.username+"\n"+
                    "/"+spec.root.joinToString("/")+"\n"+pin.text
                confirm(getString(R.string.sftp_candidate_confirm)+"\n"+detail) {
                    prepare(adapter)
                }
            }
        } else if (pending!=null || running || pickerOpen) {
            line(getString(R.string.connect_working))
            if (running) button(R.string.cancel_read,!current.cancelling) { stopWork(); render() }
        } else {
            button(R.string.refresh) { chooseKey(current.refresh()) }
            button(R.string.sftp_candidate_up,current.depth>0) { chooseKey(current.up()) }
            val listing=current.current
            if (listing!=null) {
                line("/"+listing.relative.joinToString("/"))
                line(getString(R.string.sftp_candidate_skipped,listing.skipped))
                for (entry in listing.entries) {
                    val directory=entry.attributes.kind==SftpNodeKind.DIRECTORY
                    root.addView(Button(this).apply {
                        text=entry.name+(if (directory) "/" else " · "+entry.attributes.bytes+" B")
                        isEnabled=directory || current.canStage(listing,entry)
                        setOnClickListener {
                            if (active && screen===owner) {
                                if (directory) chooseKey(current.enter(listing,entry))
                                else confirm(getString(R.string.sftp_candidate_read,entry.name,
                                    entry.attributes.bytes.toString())) { chooseKey(current.stage(listing,entry)) }
                            }
                        }
                    })
                }
            }
            button(R.string.sftp_candidate_disconnect) {
                current.close(); transport?.close(); browser=null; transport=null; notice=null; render()
            }
        }
        button(R.string.connect_close) { stopWork(); finish() }
        setContentView(ScrollView(this).apply { isFillViewport=true; addView(root) })
    }

    override fun onPause() {
        active=false
        secret?.text?.clear()
        dialog?.dismiss(); dialog=null; secret=null
        // A deliberately launched key/permission picker may pause the
        // screen, but it never permits a network worker while inactive.
        if ((!pickerOpen && !permissionPending) || running) {
            retire()
            finish()
        }
        super.onPause()
    }

    override fun onDestroy() {
        AppSensitiveSessions.remove(globalRevoke)
        retire()
        super.onDestroy()
    }
}
