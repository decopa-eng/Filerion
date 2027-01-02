package com.decopa.filerion

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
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
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Candidate-only foreground FTPS browser. Fresh password for every operation. */
internal class FtpsCandidateActivity : Activity() {
    companion object {
        private val worker=ThreadPoolExecutor(0,1,20L,TimeUnit.SECONDS,SynchronousQueue<Runnable>())
    }
    @Volatile private var active = false
    @Volatile private var grant: SensitiveSessionEpoch.Token? = null
    private val globalRevoke: () -> Unit = { retire(); finish() }
    private var screen = Any()
    private var permissionPending = false
    private var permissionReturned = false
    private var browser: FtpsBrowserSession? = null
    private var transport: FtpsLanTransport? = null
    private var pending: FtpsBrowserSession.Work? = null
    private var running = false
    private var dialog: AlertDialog? = null
    private var secret: EditText? = null
    private var notice: String? = null

    private fun permitted() = grant?.let { AppSensitiveSessions.epoch.current(it) } == true &&
        packageName == "com.decopa.filerion.ftpstest" &&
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
    }

    @Suppress("DEPRECATION")
    private fun requestLocal() {
        if (!active || permissionPending || android.os.Build.VERSION.SDK_INT<37 ||
            packageName!="com.decopa.filerion.ftpstest") return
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
        val d=AlertDialog.Builder(this).setTitle(R.string.ftps_candidate_title)
            .setMessage(message).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.connect_continue,null).create()
        dialog=d
        d.setOnDismissListener { if(dialog===d) dialog=null }
        d.show()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if(active && screen===owner && permitted() && dialog===d) {
                d.dismiss()
                action()
            }
        }
    }

    private fun abandon() {
        pending?.let { browser?.abandon(it) }
        pending=null
        notice=getString(R.string.connect_cancelled)
        render()
    }

    private fun choosePassword(work: FtpsBrowserSession.Work?) {
        val owner=browser ?: return
        if(work==null) return
        if(!active || !permitted() || !owner.admitted || work.cancelled || pending!=null || running) {
            owner.abandon(work); render(); return
        }
        pending=work
        render()
        if(!active || browser!==owner || pending!==work || !permitted() || !owner.admitted || work.cancelled) {
            owner.abandon(work)
            if(active && browser===owner && pending===work) { pending=null; render() }
            return
        }
        val input=EditText(this).apply {
            hint=getString(R.string.ftps_candidate_password)
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled=false
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters=arrayOf(InputFilter.LengthFilter(1025))
            setSingleLine(true); setLongClickable(false); setTextIsSelectable(false)
        }
        secret=input
        var dispatched=false
        dialog=AlertDialog.Builder(this).setTitle(R.string.ftps_candidate_password)
            .setMessage(R.string.ftps_candidate_password_notice).setView(input)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.connect_continue) { _,_ ->
                val password=CharArray(input.text.length)
                for(i in password.indices) password[i]=input.text[i]
                input.text.clear()
                if(!active || !permitted() || browser!==owner || !owner.admitted ||
                    pending!==work || work.cancelled || transport?.acceptsPassword(password)!=true) {
                    password.fill('\u0000')
                } else {
                    dispatched=true
                    dispatch(work,password)
                }
            }.create().also { d ->
                d.setOnDismissListener {
                    input.text.clear()
                    if(secret===input) secret=null
                    if(!dispatched && active && pending===work) abandon()
                }
                d.show()
                d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
    }

    private fun dispatch(work: FtpsBrowserSession.Work,password: CharArray) {
        val owner=browser
        val adapter=transport
        if(!active || owner==null || adapter==null || pending!==work || running || !permitted() ||
            !owner.admitted || work.cancelled) {
            password.fill('\u0000'); abandon(); return
        }
        running=true
        notice=getString(R.string.connect_working)
        render()
        if(!active || browser!==owner || pending!==work || !permitted() || !owner.admitted || work.cancelled) {
            password.fill('\u0000')
            owner.abandon(work)
            if(active && browser===owner && pending===work) { pending=null; running=false; render() }
            return
        }
        try {
            worker.execute {
                var ran=false
                try { ran=adapter.execute(work,password) }
                catch(_: Exception) {}
                finally { password.fill('\u0000') }
                runOnUiThread {
                    if(!active || browser!==owner || pending!==work) return@runOnUiThread
                    if(!permitted() || !owner.admitted) { retire(); finish(); return@runOnUiThread }
                    pending=null; running=false
                    val userCancelled=work.cancelled
                    val completed=if(ran) owner.finish(work) else owner.abandon(work)
                    notice=when(completed?.status) {
                        FtpsBrowserSession.Status.LISTED -> null
                        FtpsBrowserSession.Status.STAGED -> getString(R.string.connect_staged)+"\n"+completed.operationId
                        FtpsBrowserSession.Status.CANCELLED -> getString(R.string.connect_cancelled)
                        else -> getString(R.string.ftps_candidate_failed)
                    }
                    if(!ran && !userCancelled) notice=getString(R.string.ftps_candidate_failed)
                    render()
                }
            }
        } catch(_: RejectedExecutionException) {
            password.fill('\u0000'); running=false
            abandon(); notice=getString(R.string.connect_busy); render()
        }
    }

    private fun prepare(adapter: FtpsLanTransport) {
        if (!active || running || browser!=null || !permitted()) return
        val epoch=grant ?: return
        running=true
        notice=getString(R.string.connect_working)
        render()
        if(!active || grant!==epoch || !permitted() || !running) return
        try {
            worker.execute {
                val prepared=try {
                    FtpsBrowserSession(FtpsReadOnly(adapter.approvedSpec,adapter,
                        AppCopyWorkspace.get(applicationContext))) {
                        active && grant===epoch && permitted()
                    }
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || isFinishing || grant!==epoch || !running) {
                        prepared?.close()
                        return@runOnUiThread
                    }
                    running=false
                    if (prepared==null || !permitted() || !prepared.admitted) {
                        prepared?.close()
                        notice=getString(R.string.ftps_candidate_failed)
                        render()
                    } else {
                        transport=adapter
                        browser=prepared
                        choosePassword(prepared.refresh())
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            running=false
            notice=getString(R.string.connect_busy)
            render()
        }
    }

    private fun stopWork() { browser?.cancel() }

    private fun render() {
        if (!active) return
        if (grant?.let { AppSensitiveSessions.epoch.current(it) } != true || browser?.admitted==false) {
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
        line(getString(R.string.ftps_candidate_title))
        line(getString(R.string.ftps_candidate_notice))
        notice?.let { line(it) }
        val current=browser
        if (!permitted()) {
            line(getString(R.string.connect_local_permission_notice))
            button(R.string.connect_local_permission,!permissionPending) { requestLocal() }
        } else if (current==null && running) {
            line(getString(R.string.connect_working))
        } else if (current==null) {
            val origin=field(R.string.ftps_candidate_origin,512)
            val account=field(R.string.ftps_candidate_account,128)
            val folder=field(R.string.connect_folder,8192,"/")
            button(R.string.connect_validate) {
                val epoch=grant ?: return@button
                val adapter=FtpsLanTransport.create(origin.text.toString(),account.text.toString(),
                    folder.text.toString()) { active && grant===epoch && permitted() }
                if (adapter==null) { origin.error=getString(R.string.connect_invalid); return@button }
                val spec=adapter.approvedSpec
                val detail="ftps://"+spec.host+":"+spec.port+"\n"+spec.username+"\n"+
                    "/"+spec.root.joinToString("/")
                confirm(getString(R.string.ftps_candidate_confirm)+"\n"+detail) {
                    prepare(adapter)
                }
            }
        } else if (pending!=null || running) {
            line(getString(R.string.connect_working))
            if (running) button(R.string.cancel_read,!current.cancelling) { stopWork(); render() }
        } else {
            button(R.string.refresh) { choosePassword(current.refresh()) }
            button(R.string.ftps_candidate_up,current.depth>0) { choosePassword(current.up()) }
            val listing=current.current
            if (listing!=null) {
                line("/"+listing.relative.joinToString("/"))
                line(getString(R.string.ftps_candidate_skipped,listing.skipped))
                for (entry in listing.entries) {
                    val directory=entry.attributes.kind==FtpsMachineFacts.Kind.DIRECTORY
                    root.addView(Button(this).apply {
                        text=entry.name+(if (directory) "/" else " · "+entry.attributes.bytes+" B")
                        isEnabled=directory || current.canStage(listing,entry)
                        setOnClickListener {
                            if (active && screen===owner) {
                                if (directory) choosePassword(current.enter(listing,entry))
                                else confirm(getString(R.string.ftps_candidate_read,entry.name,
                                    entry.attributes.bytes.toString())) { choosePassword(current.stage(listing,entry)) }
                            }
                        }
                    })
                }
            }
            button(R.string.ftps_candidate_disconnect) {
                current.close(); browser=null; transport=null; notice=null; render()
            }
        }
        button(R.string.connect_close) { stopWork(); finish() }
        setContentView(ScrollView(this).apply { isFillViewport=true; addView(root) })
    }

    private fun retire(keepPermissionRequest: Boolean = false) {
        active=false
        screen=Any()
        if (!keepPermissionRequest) {
            grant=null
            permissionPending=false
            permissionReturned=false
        }
        stopWork()
        browser?.close(); browser=null; transport=null; pending=null; running=false
        secret?.text?.clear(); secret=null
        val oldDialog=dialog; dialog=null
        oldDialog?.dismiss()
    }

    override fun onPause() {
        val expectedPermissionPause=permissionPending && browser==null && !running
        retire(keepPermissionRequest=expectedPermissionPause)
        if (!expectedPermissionPause) finish()
        super.onPause()
    }

    override fun onDestroy() {
        AppSensitiveSessions.remove(globalRevoke)
        retire()
        super.onDestroy()
    }
}
