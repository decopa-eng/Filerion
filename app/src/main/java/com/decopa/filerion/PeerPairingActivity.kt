package com.decopa.filerion

import android.app.Activity
import android.app.AlertDialog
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
import com.decopa.filerion.core.AndroidPeerIdentity
import com.decopa.filerion.core.PeerCertificateEnrollment
import com.decopa.filerion.core.PeerPairingCard
import com.decopa.filerion.storage.AppPeerTrust
import com.decopa.filerion.storage.AppSensitiveSessions
import com.decopa.filerion.core.SensitiveSessionEpoch
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Local-only pairing management. No discovery, network or private-key export. */
internal class PeerPairingActivity : Activity() {
    companion object {
        private val worker = ThreadPoolExecutor(0,1,20L,TimeUnit.SECONDS,SynchronousQueue<Runnable>())
    }
    private data class Snapshot(val card: String?, val localFingerprint: String?,
                                val peerFingerprint: String?, val peerPin: ByteArray?)
    private val active = AtomicBoolean(false)
    @Volatile private var grant: SensitiveSessionEpoch.Token? = null
    private var screen = Any()
    private val globalRevoke: () -> Unit = { retire(); finish() }

    private fun admitted() = active.get() &&
        grant?.let { AppSensitiveSessions.epoch.current(it) } == true

    private fun retire() {
        active.set(false)
        grant = null
        screen = Any()
        snapshot?.peerPin?.fill(0)
        snapshot = null
        busy = false
        val old = dialog
        dialog = null
        old?.dismiss()
    }
    private var busy = false
    private var snapshot: Snapshot? = null
    private var notice: Int? = null
    private var dialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (!AppSensitiveSessions.canEnter(applicationContext)) { finish(); return }
        grant = AppSensitiveSessions.epoch.capture()
        if (grant == null) { finish(); return }
        AppSensitiveSessions.add(globalRevoke)
        active.set(true)
        runAction { }
    }

    private fun readSnapshot(): Snapshot {
        val identity = AndroidPeerIdentity.load()
        val der = identity?.certificate?.encoded
        val record = AppPeerTrust.get(applicationContext).read()
        return Snapshot(der?.let { PeerPairingCard.encode(it) },
            der?.let { PeerCertificateEnrollment.candidateFingerprint(it) },
            record?.certificate?.encoded?.let { PeerCertificateEnrollment.candidateFingerprint(it) },
            record?.fingerprint())
    }

    private fun runAction(action: (() -> Boolean) -> Unit) {
        if (!admitted() || busy) return
        busy = true
        snapshot = null
        notice = null
        val owner = grant ?: return
        render()
        try {
            worker.execute {
                val result = try {
                    val stopped = { !admitted() || grant !== owner }
                    if (stopped()) throw IOException("Pairing screen closed")
                    action(stopped)
                    if (stopped()) throw IOException("Pairing screen closed")
                    readSnapshot()
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!admitted() || grant !== owner) {
                        result?.peerPin?.fill(0)
                        return@runOnUiThread
                    }
                    busy = false
                    snapshot = result
                    notice = if (result == null) R.string.peer_pairing_failed else null
                    render()
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            busy = false
            notice = R.string.connect_busy
            render()
        }
    }

    private fun confirm(message: String, action: () -> Unit) {
        if (!admitted() || busy) return
        val owner = screen
        dialog?.dismiss()
        val d = AlertDialog.Builder(this).setTitle(R.string.peer_pairing_title)
            .setMessage(message).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.connect_continue,null).create()
        dialog = d
        d.setOnDismissListener { if (dialog === d) dialog = null }
        d.show()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (admitted() && !busy && screen === owner && dialog === d) {
                d.dismiss()
                action()
            }
        }
    }

    private fun render() {
        if (!admitted()) return
        screen = Any()
        val owner = screen
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            val pad = (16 * resources.displayMetrics.density).toInt()
            setOnApplyWindowInsetsListener { view,insets ->
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or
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
        fun line(value: String, selectable: Boolean = false) {
            root.addView(TextView(this).apply {
                text = value; textSize = 16f; isSaveEnabled = false
                if (selectable) setTextIsSelectable(true)
            })
        }
        fun button(label: Int, action: () -> Unit) {
            root.addView(Button(this).apply {
                text = getString(label)
                setOnClickListener { if (admitted() && !busy && screen === owner) action() }
            })
        }
        fun input(hintId: Int, max: Int) = EditText(this).apply {
            hint = getString(hintId)
            isSaveEnabled = false
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters = arrayOf(InputFilter.LengthFilter(max+1))
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        line(getString(R.string.peer_pairing_title))
        line(getString(R.string.peer_pairing_notice))
        notice?.let { line(getString(it)) }
        val current = snapshot
        if (busy) line(getString(R.string.connect_working))
        else if (current == null) button(R.string.refresh) { runAction {} }
        else if (current.card == null || current.localFingerprint == null) {
            line(getString(R.string.peer_pairing_no_identity))
            button(R.string.peer_pairing_create) {
                confirm(getString(R.string.peer_pairing_create_confirm)) {
                    runAction { stopped -> AndroidPeerIdentity.createExplicitly(stopped) }
                }
            }
        } else {
            line(getString(R.string.peer_pairing_local))
            line(current.localFingerprint,true)
            line(getString(R.string.peer_pairing_card))
            line(current.card,true)
        }
        if (!busy && current != null) {
            if (current.peerFingerprint != null && current.peerPin != null) {
                line(getString(R.string.peer_pairing_enrolled))
                line(current.peerFingerprint,true)
                button(R.string.peer_pairing_forget) {
                    confirm(getString(R.string.peer_pairing_forget_confirm,current.peerFingerprint)) {
                        runAction { stopped ->
                            if (stopped()) throw IOException("Pairing screen closed")
                            if (!AppPeerTrust.get(applicationContext).forget(current.peerPin,stopped))
                                throw IOException("Peer record changed")
                        }
                    }
                }
            } else if (current.localFingerprint != null && current.card != null) {
                val card = input(R.string.peer_pairing_import,PeerPairingCard.MAX_TEXT)
                val pin = input(R.string.peer_pairing_expected,64)
                root.addView(card); root.addView(pin)
                button(R.string.peer_pairing_check) {
                    val der = PeerPairingCard.decode(card.text.toString())
                    val expected = pin.text.toString()
                    val candidate = der?.let { PeerCertificateEnrollment.candidateFingerprint(it) }
                    if (der == null || candidate == null || candidate != expected ||
                        candidate == current.localFingerprint) {
                        pin.error = getString(R.string.peer_pairing_invalid)
                    } else {
                        confirm(getString(R.string.peer_pairing_confirm,candidate)) {
                            runAction { stopped ->
                                val local = AndroidPeerIdentity.load() ?: throw IOException("Missing identity")
                                val peer = PeerCertificateEnrollment.approve(der,expected)
                                    ?: throw IOException("Invalid peer")
                                if (PeerCertificateEnrollment.candidateFingerprint(local.certificate.encoded) != current.localFingerprint ||
                                    MessageDigest.isEqual(local.certificate.publicKey.encoded,peer.publicKey.encoded))
                                    throw IOException("Local identity conflict")
                                if (stopped()) throw IOException("Pairing screen closed")
                                AppPeerTrust.get(applicationContext).enroll(der,expected,stopped)
                            }
                        }
                    }
                }
            }
        }
        root.addView(Button(this).apply {
            text = getString(R.string.connect_close)
            setOnClickListener { finish() }
        })
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(root) })
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || !AppSensitiveSessions.canEnter(applicationContext) ||
            grant?.let { AppSensitiveSessions.epoch.current(it) } != true) {
            retire(); finish(); return
        }
        active.set(true)
    }

    override fun onPause() {
        active.set(false)
        dialog?.dismiss()
        dialog = null
        // Idle pairing inputs and the public card remain available when the
        // owner switches apps to copy text. Never resume a pending mutation.
        if (busy) {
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
