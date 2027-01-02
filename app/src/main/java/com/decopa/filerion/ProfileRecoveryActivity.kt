package com.decopa.filerion

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputFilter
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.decopa.filerion.core.ExportRequestCodes
import com.decopa.filerion.core.ProfileCatalog
import com.decopa.filerion.core.ProfileRecoveryWorkspace
import com.decopa.filerion.core.ProfileScreenOwner
import com.decopa.filerion.core.RecoveryInventory
import com.decopa.filerion.core.SinglePickerResult
import com.decopa.filerion.core.WorkspaceAccessBroker
import com.decopa.filerion.storage.AppProfileWorkspace
import com.decopa.filerion.storage.SafProfileDocument
import java.io.IOException
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Isolated profile recovery UI; not a switch of the legacy Explorer,
 * Vault or persisted tree-grant workspace. No saved authentication state. */
internal class ProfileRecoveryActivity : Activity() {
    private companion object {
        const val NEXT = "profile_next_request"
        const val DISPLAY_MS = 60_000L
        val screens = ProfileScreenOwner()
        val worker = ThreadPoolExecutor(0,1,20L,TimeUnit.SECONDS,SynchronousQueue<Runnable>())
        val cancellationWorker = ThreadPoolExecutor(0,1,20L,TimeUnit.SECONDS,SynchronousQueue<Runnable>())
    }
    private class Work {
        val signal = CancellationSignal()
        private val cancelled = AtomicBoolean(false)
        fun stopped() = cancelled.get()
        fun stop() {
            if (!cancelled.compareAndSet(false,true)) return
            try { cancellationWorker.execute { try { signal.cancel() } catch (_: RuntimeException) {} } }
            catch (_: RejectedExecutionException) {}
        }
    }
    private sealed interface Pending {
        val request: Int
        data class Catalog(override val request: Int,val start: Long) : Pending
        data class Profile(override val request: Int,val start: Long,val catalog: ProfileCatalog.Snapshot,
                           val profile: ProfileCatalog.Profile,val challenge: WorkspaceAccessBroker.Challenge,
                           val uri: Uri?) : Pending
        data class Pick(override val request: Int,val catalog: ProfileCatalog.Snapshot,
                        val profile: ProfileCatalog.Profile) : Pending
    }
    private data class Opened(val catalog: ProfileCatalog.Snapshot,val profile: ProfileCatalog.Profile,
                              val session: WorkspaceAccessBroker.Session,val inventory: RecoveryInventory)
    private lateinit var owner: ProfileRecoveryWorkspace
    private var lease: ProfileScreenOwner.Lease? = null
    private var active = false
    private var focused = false
    private var requests = ExportRequestCodes()
    private var pending: Pending? = null
    private var ready: (() -> Unit)? = null
    private var work: Work? = null
    private var snapshot: ProfileCatalog.Snapshot? = null
    private var catalogVisible = false
    private var opened: Opened? = null
    private var notice: Int? = null
    private var screen = Any()
    private val handler = Handler(Looper.getMainLooper())
    private var displayExpiry: Runnable? = null
    private var displayStart: Long? = null

    private val globalRevoke: () -> Unit = {
        active = false
        pending = null
        ready = null
        requests.clear()
        // The global epoch is already revoked; avoid waiting for catalog I/O.
        clearDisplay(preserveChallenge=true)
        render()
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (!com.decopa.filerion.storage.AppSensitiveSessions.canEnter(applicationContext)) {
            finish()
            return
        }
        lease = screens.acquire()
        if (lease == null) {
            finish()
            return
        }
        owner = AppProfileWorkspace.get(applicationContext)
        requests = ExportRequestCodes(savedInstanceState?.getInt(NEXT,ExportRequestCodes.LAST+1)
            ?: ExportRequestCodes.FIRST)
        com.decopa.filerion.storage.AppSensitiveSessions.add(globalRevoke)
        render()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(NEXT,requests.nextUnused)
        super.onSaveInstanceState(outState)
    }
    override fun onResume() {
        super.onResume()
        if (!screens.owns(lease) || isFinishing ||
            !com.decopa.filerion.storage.AppSensitiveSessions.canEnter(applicationContext)) {
            finish()
            return
        }
        active = true
        render()
        drainReady()
    }

    private fun drainReady() {
        if (!active || !screens.owns(lease) || !hasWindowFocus()) return
        val next = ready ?: return
        ready = null
        next()
    }
    override fun onPause() {
        active = false
        focused = false
        if (!screens.owns(lease)) {
            super.onPause()
            return
        }
        ready = null
        clearDisplay(preserveChallenge=pending is Pending.Profile)
        render()
        super.onPause()
    }
    override fun onDestroy() {
        com.decopa.filerion.storage.AppSensitiveSessions.remove(globalRevoke)
        val held = lease
        if (held != null && screens.owns(held)) {
            active = false
            pending = null
            ready = null
            requests.clear()
            clearDisplay()
            screens.release(held)
        }
        lease = null
        super.onDestroy()
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!screens.owns(lease)) return
        val lost = focused && !hasFocus
        focused = hasFocus
        if (active && lost && pending == null) {
            ready = null
            clearDisplay()
            render()
        } else if (active && hasFocus) {
            drainReady()
        }
    }

    private fun clearDisplay(preserveChallenge: Boolean = false) {
        val running = work
        work = null
        running?.stop()
        // During catalog/activation I/O the worker will retire its own
        // binding on cancellation; never wait on its monitor on the UI thread.
        if (!preserveChallenge && (running == null || opened != null)) owner.lock()
        displayExpiry?.let { handler.removeCallbacks(it) }
        displayExpiry = null
        displayStart = null
        snapshot = null
        catalogVisible = false
        opened = null
        notice = null
    }

    private fun visibleNow(): Boolean {
        val start = displayStart ?: return false
        val now = SystemClock.elapsedRealtime()
        val session = opened?.session
        return active && now >= start && now-start < DISPLAY_MS &&
            (session == null || (now >= session.start && now-session.start < WorkspaceAccessBroker.SESSION_MS))
    }
    private fun display() {
        displayExpiry?.let { handler.removeCallbacks(it) }
        val start = SystemClock.elapsedRealtime()
        displayStart = start
        val expiry = Runnable {
            if (displayStart == start) {
                clearDisplay()
                notice = R.string.profile_locked
                render()
            }
        }
        displayExpiry = expiry
        val remaining = opened?.session?.let {
            (WorkspaceAccessBroker.SESSION_MS - (start-it.start)).coerceIn(0L,DISPLAY_MS)
        } ?: DISPLAY_MS
        if (remaining == 0L || !handler.postDelayed(expiry,remaining)) clearDisplay()
    }

    private fun secureDevice(): Boolean = try {
        getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
    } catch (_: RuntimeException) { false }

    @Suppress("DEPRECATION")
    private fun credentialIntent(): Intent? = try {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard?.isDeviceSecure == true) keyguard.createConfirmDeviceCredentialIntent(
            getString(R.string.profile_recovery_title),getString(R.string.profile_auth_description))
        else null
    } catch (_: RuntimeException) { null }

    @Suppress("DEPRECATION")
    private fun launchCredential(catalog: ProfileCatalog.Snapshot? = null,
                                 profile: ProfileCatalog.Profile? = null,
                                 challenge: WorkspaceAccessBroker.Challenge? = null,uri: Uri? = null) {
        if (!active || pending != null || work != null) { owner.lock(); return }
        val intent = credentialIntent()
        val request = if (intent != null) requests.allocate() else null
        if (request == null || intent == null) {
            clearDisplay()
            notice = R.string.explorer_lock_needs_credential
            render()
            return
        }
        val now = SystemClock.elapsedRealtime()
        pending = if (catalog == null || profile == null || challenge == null) Pending.Catalog(request,now)
            else Pending.Profile(request,now,catalog,profile,challenge,uri)
        clearDisplay(preserveChallenge=pending is Pending.Profile)
        render()
        try { startActivityForResult(intent,request) } catch (_: RuntimeException) {
            pending = null
            requests.clear()
            clearDisplay()
            notice = R.string.profile_failed
            render()
        }
    }

    @Suppress("DEPRECATION")
    private fun pick(value: Opened) {
        if (!visibleNow() || opened !== value || pending != null || work != null) return
        val request = requests.allocate() ?: return
        pending = Pending.Pick(request,value.catalog,value.profile)
        clearDisplay()
        render()
        try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        },request) } catch (_: RuntimeException) {
            pending = null
            requests.clear()
            notice = R.string.profile_failed
            render()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int,resultCode: Int,data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (!screens.owns(lease)) return
        val expected = pending ?: return
        if (expected.request != requestCode || !requests.consume(requestCode)) return
        pending = null
        val resume: () -> Unit = when (expected) {
            is Pending.Pick -> {
                val clip = data?.clipData
                val uri = SinglePickerResult.resolve(data?.data,clip?.itemCount) { clip?.getItemAt(0)?.uri }
                val admitted = resultCode == RESULT_OK && uri != null && data != null &&
                    data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
                val action: () -> Unit = {
                    if (admitted) prepareProfile(expected.catalog,expected.profile,requireNotNull(uri))
                    else { clearDisplay(); render() }
                }
                action
            }
            is Pending.Catalog -> {
                val admitted = fresh(expected.start,resultCode)
                val action: () -> Unit = {
                    if (admitted && fresh(expected.start,resultCode)) loadCatalog() else denied()
                }
                action
            }
            is Pending.Profile -> {
                val admitted = fresh(expected.start,resultCode)
                val action: () -> Unit = {
                    if (admitted && fresh(expected.start,resultCode)) openProfile(expected) else denied()
                }
                action
            }
        }
        if (!screens.owns(lease)) return
        ready = resume
        drainReady()
    }

    private fun fresh(start: Long,resultCode: Int): Boolean {
        val now = SystemClock.elapsedRealtime()
        return resultCode == RESULT_OK && secureDevice() && now >= start &&
            now-start < WorkspaceAccessBroker.CHALLENGE_MS
    }
    private fun denied() {
        clearDisplay()
        notice = R.string.profile_failed
        render()
    }

    private fun <T : Any> dispatch(action: (Work) -> T,deliver: (T) -> Unit) {
        if (!active || !screens.owns(lease) || !hasWindowFocus() ||
            work != null || pending != null) return
        val running = Work()
        work = running
        render()
        try {
            worker.execute {
                val result = try {
                    if (running.stopped()) throw IOException("Inactive profile work")
                    action(running)
                } catch (_: Exception) { null }
                if (running.stopped()) owner.lock()
                runOnUiThread {
                    if (!active || !screens.owns(lease) || work !== running ||
                        running.stopped()) return@runOnUiThread
                    work = null
                    if (!hasWindowFocus() || result == null) denied() else { deliver(result); render() }
                }
            }
        } catch (_: RejectedExecutionException) {
            work = null
            denied()
        }
    }

    private data class CatalogView(val snapshot: ProfileCatalog.Snapshot?)
    private fun loadCatalog() = dispatch({ CatalogView(owner.readCatalog()) }) {
        snapshot = it.snapshot
        catalogVisible = true
        display()
    }

    private fun createProfile(expected: ProfileCatalog.Snapshot?,label: String) {
        if (!visibleNow() || !catalogVisible || snapshot != expected ||
            label.isBlank() || label.length > 80) return
        dispatch({ running ->
            if (running.stopped()) throw IOException("Inactive profile work")
            if (expected == null) owner.initialize(label) else owner.add(expected,label)
        }) {
            if (!visibleNow()) { clearDisplay(); return@dispatch }
            snapshot = it
            catalogVisible = true
        }
    }

    private fun prepareProfile(catalog: ProfileCatalog.Snapshot,profile: ProfileCatalog.Profile,uri: Uri? = null) {
        if (uri == null && (!visibleNow() || !catalogVisible || snapshot != catalog)) return
        dispatch({ running ->
            if (running.stopped() || !owner.activate(catalog,profile.id)) throw IOException("Profile unavailable")
            requireNotNull(owner.beginAuthentication())
        }) { challenge -> launchCredential(catalog,profile,challenge,uri) }
    }

    private fun openProfile(expected: Pending.Profile) = dispatch({ running ->
        val session = owner.completeAuthentication(expected.challenge,true)
            ?: throw IOException("Profile authentication expired")
        if (running.stopped() || session.profile != expected.profile.id) throw IOException("Inactive profile")
        expected.uri?.let {
            SafProfileDocument(applicationContext).stage(owner,session,it,running.signal,running::stopped)
        }
        val inventory = owner.inventory(session,running::stopped)
        if (!owner.permitsDelivery(session)) throw IOException("Profile delivery unavailable")
        Opened(expected.catalog,expected.profile,session,inventory)
    }) {
        opened = it
        display()
    }

    private fun render() {
        if (!screens.owns(lease)) return
        if (displayStart != null && !visibleNow() && pending == null) clearDisplay()
        val identity = Any()
        screen = identity
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (16*resources.displayMetrics.density).toInt()
            setPadding(padding,padding,padding,padding)
        }
        fun line(value: String,size: Float = 15f) {
            column.addView(TextView(this).apply { text = value; textSize = size; setTextIsSelectable(false) })
        }
        fun button(label: String,action: () -> Unit) {
            column.addView(Button(this).apply {
                text = label
                isEnabled = active && pending == null && ready == null && work == null
                setOnClickListener {
                    if (active && hasWindowFocus() && screen === identity && pending == null && ready == null && work == null) action()
                }
            })
        }
        line(getString(R.string.profile_recovery_title),23f)
        line(getString(R.string.profile_recovery_notice))
        notice?.let { line(getString(it)) }
        val current = opened
        when {
            work != null || pending != null -> line(getString(R.string.profile_working))
            current != null && visibleNow() -> {
                line(current.profile.label,20f)
                line(getString(R.string.profile_inventory,current.inventory.candidates.size,
                    current.inventory.externalReviews.size,current.inventory.protectedEntries))
                current.inventory.candidates.take(32).forEach { row ->
                    line(row.checkpoint.id.toString()+" · "+android.text.format.Formatter.formatFileSize(this,row.bytes))
                }
                button(getString(R.string.profile_import)) { pick(current) }
                button(getString(R.string.profile_lock)) { clearDisplay(); render() }
            }
            catalogVisible && visibleNow() -> {
                val observed = snapshot
                if (observed != null) observed.profiles.forEach { profile ->
                    button(profile.label+" · "+profile.id.toString()) { prepareProfile(observed,profile) }
                }
                if ((observed?.profiles?.size ?: 0) < WorkspaceAccessBroker.MAX_PROFILES) {
                    val input = EditText(this).apply {
                        hint = getString(R.string.profile_label)
                        filters = arrayOf(InputFilter.LengthFilter(80))
                        setSingleLine(true)
                        isSaveEnabled = false
                        importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                        if (android.os.Build.VERSION.SDK_INT >= 30)
                            importantForContentCapture = android.view.View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
                    }
                    column.addView(input)
                    button(getString(R.string.profile_create)) { createProfile(observed,input.text.toString()) }
                }
                button(getString(R.string.profile_lock)) { clearDisplay(); render() }
            }
            else -> button(getString(R.string.profile_open_catalog)) { launchCredential() }
        }
        val scroll = ScrollView(this).apply { addView(column) }
        scroll.setOnApplyWindowInsetsListener { view,insets ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left,bars.top,bars.right,bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft,insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,insets.systemWindowInsetBottom)
            }
            insets
        }
        setContentView(scroll)
        scroll.requestApplyInsets()
    }
}
