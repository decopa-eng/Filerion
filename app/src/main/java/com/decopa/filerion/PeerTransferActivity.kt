package com.decopa.filerion

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.CancellationSignal
import com.decopa.filerion.storage.SafNewDocumentExporter
import android.os.Bundle
import android.os.SystemClock
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.decopa.filerion.core.*
import com.decopa.filerion.storage.AppCopyWorkspace
import com.decopa.filerion.storage.AppSensitiveSessions
import com.decopa.filerion.storage.AppPeerTrust
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** First manual foreground transfer slice; isolated network-enabled candidate only.
 * Optional foreground discovery and explicit new-document save only;
 * no automatic publication, path transfer or background listener. */
internal class PeerTransferActivity : Activity() {
    companion object {
        private val worker = ThreadPoolExecutor(0,1,20L,TimeUnit.SECONDS,SynchronousQueue<Runnable>())
        const val EXTRA_COPY = "com.decopa.filerion.peer.COPY"
        const val EXTRA_NAME = "com.decopa.filerion.peer.NAME"
        const val EXTRA_MIME = "com.decopa.filerion.peer.MIME"
        private const val PICK_SAVE = 7201
        private val cancellationWorker = ThreadPoolExecutor(0,1,20L,TimeUnit.SECONDS,SynchronousQueue<Runnable>())
    }
    private data class Inventory(val local: String, val peer: String,
                                 val copies: List<PrivateStageReceipt>, val links: Map<InetAddress,PeerLocalLink>) {
        val addresses: List<InetAddress> get() = links.keys.toList()
        fun retire() = links.values.forEach { it.retire() }
    }
    private class Job(private val live: () -> Boolean) {
        val cancelled = AtomicBoolean(false)
        val session = AtomicReference<PeerTransferSession?>(null)
        val signal = CancellationSignal()
        fun stop() {
            cancelled.set(true); session.get()?.close()
            try { cancellationWorker.execute { signal.cancel() } }
            catch (_: RejectedExecutionException) { /* cancellation flag remains terminal */ }
        }
        fun stopped() = cancelled.get() || !live()
        fun check() { if (stopped() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled() }
    }

    @Volatile private var active = false
    @Volatile private var grant: SensitiveSessionEpoch.Token? = null
    private val globalRevoke: () -> Unit = { retire(); finish() }

    private fun admitted() = active &&
        grant?.let { AppSensitiveSessions.epoch.current(it) } == true

    private fun retire() {
        active = false
        grant = null
        screen = Any()
        job?.stop()
        job = null
        savePicker.clear()
        pickerOpen = false; pickerReturned = false
        permissionPending = false; permissionReturned = false
        inventory?.retire()
        inventory = null; outgoing = null; received = null
        initialCopy = null; initialMetadata = null
        sendLocal = ""; sendRemote = ""; sendPort = ""
        busy = false; saving = false; transferring = false
        saveSample = null; saveText = null; saveBar = null
        val old = dialog
        dialog = null
        old?.dismiss()
    }
    private var busy = false
    private var screen = Any()
    private var inventory: Inventory? = null
    private var outgoing: PeerTransferCard.Preview? = null
    private var sendLocal = ""
    private var sendRemote = ""
    private var sendPort = "47473"
    private var initialCopy: UUID? = null
    private var initialMetadata: PeerTransferCard.Metadata? = null
    private data class Received(val receipt: PrivateStageReceipt, val metadata: PeerTransferCard.Metadata?)
    private var received: Received? = null
    private var saveUnconfirmed = false
    private var saving = false
    private var transferring = false
    private var saveSample: TransferSample? = null
    private var saveText: TextView? = null
    private var saveBar: ProgressBar? = null
    private val savePicker = ExportPickerSession<Received,Intent>()
    private var pickerOpen = false
    private var pickerReturned = false
    private var notice: String? = null
    private var dialog: AlertDialog? = null
    private var job: Job? = null

    private var permissionPending = false
    private var permissionReturned = false
    private var renderedNetwork: Boolean? = null

    private fun hasNetwork() = admitted() && LocalNetworkAccess.granted(this)

    /** Observed permission loss invalidates network authority and hints,
     * never the already verified private receipt or its local Save action. */
    private fun clearNetworkInventory() {
        inventory?.retire()
        inventory = null; outgoing = null
        sendLocal = ""; sendRemote = ""; sendPort = "47473"
    }

    private fun approvedLink(local: InetAddress): PeerLocalLink? {
        if (!hasNetwork()) { clearNetworkInventory(); return null }
        val link = inventory?.links?.get(local) ?: return null
        if (link.stopped(force = true)) {
            clearNetworkInventory()
            notice = getString(R.string.peer_transfer_invalid)
            render()
            return null
        }
        return link
    }

    private fun permissionResult() {
        if (!admitted() || !permissionReturned) return
        permissionReturned = false
        if (hasNetwork()) refresh()
        else { notice = getString(R.string.connect_local_permission_denied); render() }
    }

    @Suppress("DEPRECATION")
    private fun requestLocalAccess() {
        if (!admitted() || busy || permissionPending || !LocalNetworkAccess.needsRequest(this)) return
        permissionPending = true
        try { requestPermissions(arrayOf(LocalNetworkAccess.PERMISSION),LocalNetworkAccess.REQUEST) }
        catch (_: Exception) {
            permissionPending = false
            notice = getString(R.string.connect_local_permission_denied)
            render()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>,
                                            grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if (requestCode != LocalNetworkAccess.REQUEST || !permissionPending) return
        permissionPending = false
        permissionReturned = true
        permissionResult()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (!AppSensitiveSessions.canEnter(applicationContext)) { finish(); return }
        grant = AppSensitiveSessions.epoch.capture()
        if (grant == null) { finish(); return }
        AppSensitiveSessions.add(globalRevoke)
        active = true
        initialCopy = intent.getStringExtra(EXTRA_COPY)?.let { raw ->
            try { UUID.fromString(raw).takeIf { it.toString() == raw } } catch (_: IllegalArgumentException) { null }
        }
        initialMetadata = if (initialCopy != null) PeerTransferCard.metadata(
            intent.getStringExtra(EXTRA_NAME),intent.getStringExtra(EXTRA_MIME)) else null
        intent.removeExtra(EXTRA_COPY)
        intent.removeExtra(EXTRA_NAME)
        intent.removeExtra(EXTRA_MIME)
        if (hasNetwork()) refresh() else render()
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || !AppSensitiveSessions.canEnter(applicationContext) ||
            grant?.let { AppSensitiveSessions.epoch.current(it) } != true) {
            retire(); finish(); return
        }
        active = true
        permissionResult()
        val ready = savePicker.take()
        if (ready != null) {
            pickerReturned = false
            saveReceived(ready.first,ready.second)
        } else if (pickerReturned) {
            pickerReturned = false
            render()
        }
        // Preserve idle form during ordinary card sharing, but never keep
        // a network-enabled screen after observed permission loss.
        if (renderedNetwork != hasNetwork()) render()
        // Idle views are retained across app switches for manual card exchange.
        // A paused active job is still cancelled and its Activity finishes.
    }

    private fun refresh() {
        if (!admitted() || busy || savePicker.busy || pickerOpen || !hasNetwork()) return
        val epoch = grant ?: return
        clearNetworkInventory()
        busy = true; notice = null
        render()
        try {
            worker.execute {
                val result = try {
                    if (!admitted() || grant !== epoch) throw StagedCopy.Cancelled()
                    val local = AndroidPeerIdentity.load() ?: throw IOException("Missing identity")
                    val trusted = AppPeerTrust.get(applicationContext).read() ?: throw IOException("Missing peer")
                    val copies = AppCopyWorkspace.get(applicationContext).recoveryInventory().candidates
                        .filter { it.checkpoint.progress.phase == CopyPhase.VERIFIED && it.bytes <= PeerReadGrant.MAX_BYTES }
                        .map { PrivateStageReceipt(it.checkpoint.id,requireNotNull(it.checkpoint.evidence)) }
                    val localPin = requireNotNull(PeerCertificateEnrollment.candidateFingerprint(local.certificate.encoded))
                    val peerPin = PeerTransferCard.hex(trusted.fingerprint())
                    if (localPin == peerPin) throw IOException("Local and remote identities coincide")
                    val links = PeerSocketOpening.availableLocalAddresses().mapNotNull { address ->
                        try { address to PeerLocalLink(address) } catch (_: Exception) { null }
                    }.toMap()
                    if (!hasNetwork()) {
                        links.values.forEach { it.retire() }
                        throw StagedCopy.Cancelled()
                    }
                    Inventory(localPin,peerPin,copies,links)
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!admitted() || grant !== epoch) {
                        result?.retire()
                        return@runOnUiThread
                    }
                    busy = false
                    inventory = if (hasNetwork()) result else null
                    if (inventory == null) result?.retire()
                    notice = if (result == null) getString(R.string.peer_transfer_pair_first) else null
                    if (result != null && inventory === result) {
                        val hint = initialCopy
                        initialCopy = null
                        if (hint != null) {
                            val copy = result.copies.firstOrNull { it.operationId == hint }
                            if (copy != null) selectCopy(result,copy,initialMetadata)
                            else notice = getString(R.string.peer_transfer_invalid)
                            initialMetadata = null
                        }
                    }
                    render()
                }
            }
        } catch (_: RejectedExecutionException) {
            busy = false; notice = getString(R.string.connect_busy); render()
        }
    }

    private fun confirm(message: String, requiresNetwork: Boolean = true, action: () -> Unit) {
        val owner = screen
        dialog?.dismiss()
        val confirmation = AlertDialog.Builder(this).setTitle(R.string.peer_transfer_title)
            .setMessage(message).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.connect_continue) { confirmed,_ ->
                if (admitted() && screen === owner && dialog === confirmed && !busy &&
                    !pickerOpen && !savePicker.busy && (!requiresNetwork || hasNetwork())) action()
            }.create()
        dialog = confirmation
        confirmation.setOnDismissListener { if (dialog === confirmation) dialog = null }
        confirmation.show()
        confirmation.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun selectCopy(current: Inventory, copy: PrivateStageReceipt,
                           metadata: PeerTransferCard.Metadata? = null) {
        val offer = PeerTransferFrame.Message(PeerTransferFrame.Kind.OFFER,UUID.randomUUID(),
            PeerReadGrant.Scope(copy.operationId,copy.evidence.bytes,copy.evidence.sha256))
        sendLocal = current.addresses.singleOrNull()?.hostAddress ?: ""
        sendRemote = ""
        sendPort = "47473"
        outgoing = if (metadata == null) PeerTransferCard.Preview(offer,current.local,current.peer)
            else requireNotNull(PeerTransferCard.named(offer,current.local,current.peer,metadata))
    }

    private fun describe(preview: PeerTransferCard.Preview): String =
        getString(R.string.peer_transfer_manifest,preview.offer.scope.bytes.toString(),
            preview.offer.scope.sha256,preview.sender,preview.recipient) +
            (preview.metadata?.let { "\n"+getString(R.string.peer_transfer_metadata,it.name,it.mime) } ?: "")

    private fun findReceiver(preview: PeerTransferCard.Preview, local: InetAddress) {
        if (!admitted() || busy || received != null || pickerOpen || savePicker.busy ||
            outgoing !== preview || !hasNetwork() || !PeerDiscovery.supported()) return
        val expected = inventory ?: return
        val link = approvedLink(local) ?: return
        val epoch = grant ?: return
        val work = Job { admitted() && grant === epoch }
        job = work; busy = true; notice = getString(R.string.peer_discovery_searching)
        render()
        try {
            worker.execute {
                val endpoint = try {
                    work.check()
                    if (link.stopped(force = true)) throw StagedCopy.Cancelled()
                    PeerDiscovery.find(applicationContext,preview.offer.session,link::admitsRemote) {
                        work.stopped() || !hasNetwork() || link.stopped()
                    }?.takeIf { endpoint ->
                        !link.stopped(force = true) && endpoint.address?.let(link::admitsRemote) == true
                    }
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!admitted() || job !== work) return@runOnUiThread
                    job = null; busy = false
                    if (!work.stopped() && hasNetwork() && inventory === expected &&
                        !link.stopped(force = true) && endpoint != null) {
                        sendRemote = endpoint.address.hostAddress ?: ""
                        sendPort = endpoint.port.toString()
                        notice = getString(R.string.peer_discovery_found)
                    } else {
                        sendRemote = ""
                        if (!hasNetwork() || link.stopped(force = true)) clearNetworkInventory()
                        notice = getString(if (work.cancelled.get()) R.string.connect_cancelled
                            else R.string.peer_discovery_not_found)
                    }
                    render()
                }
            }
        } catch (_: RejectedExecutionException) {
            work.stop(); job = null; busy = false
            notice = getString(R.string.connect_busy); render()
        }
    }

    private fun transfer(preview: PeerTransferCard.Preview, receipt: PrivateStageReceipt?,
                         local: InetAddress, remote: InetAddress, port: Int,
                         link: PeerLocalLink, advertise: Boolean = false) {
        val expected = inventory ?: return
        if (!admitted() || busy || received != null || pickerOpen || savePicker.busy || !hasNetwork()) return
        if (approvedLink(local) !== link || !link.admitsRemote(remote)) return
        val epoch = grant ?: return
        val work = Job { admitted() && grant === epoch }
        job = work; busy = true; transferring = true; saveSample = null
        outgoing = null; notice = getString(R.string.connect_working)
        val observer = progressObserver(work)
        render()
        try {
            worker.execute {
                var result: PrivateStageReceipt? = null
                var status = R.string.peer_transfer_failed
                try {
                    work.check()
                    if (!hasNetwork()) throw StagedCopy.Cancelled()
                    val identity = AndroidPeerIdentity.load() ?: throw IOException("Missing identity")
                    val store = AppPeerTrust.get(applicationContext)
                    val trusted = store.read() ?: throw IOException("Missing peer")
                    val localPin = PeerCertificateEnrollment.candidateFingerprint(identity.certificate.encoded)
                    val peerPin = PeerTransferCard.hex(trusted.fingerprint())
                    val sending = receipt != null
                    if (localPin != expected.local || peerPin != expected.peer ||
                        preview.sender != (if (sending) localPin else peerPin) ||
                        preview.recipient != (if (sending) peerPin else localPin))
                        throw IOException("Approval identity changed")
                    if (expected.links[local] !== link || link.stopped(force = true) ||
                        !link.admitsRemote(remote)) throw IOException("Approved local link unavailable")
                    fun stopped() = work.stopped() || !hasNetwork() || link.stopped()
                    val stager = AppCopyWorkspace.get(applicationContext)
                    work.check()
                    val prepared = if (receipt != null) {
                        if (preview.offer.scope != PeerReadGrant.Scope(receipt.operationId,
                            receipt.evidence.bytes,receipt.evidence.sha256)) throw IOException("Receipt changed")
                        PeerTransferSession.prepareSendObserved(store,identity,trusted.fingerprint(),
                            preview.offer.session,receipt,stager,observer,SystemClock::elapsedRealtimeNanos)
                    } else {
                        PeerTransferSession.prepareReceiveObserved(store,identity,trusted.fingerprint(),
                            preview.offer.session,preview.offer.scope,stager,observer,SystemClock::elapsedRealtimeNanos)
                    }
                    prepared.use {
                        work.session.set(prepared)
                        work.check()
                        if (!hasNetwork() || link.stopped(force = true)) throw StagedCopy.Cancelled()
                        if (receipt != null) {
                            prepared.executeConnect(InetSocketAddress(remote,port),local,::stopped)
                            status = R.string.peer_transfer_sent
                        } else {
                            val announcement: ((Int) -> AutoCloseable)? =
                                if (advertise) { bound ->
                                    if (stopped() || link.stopped(force = true)) throw StagedCopy.Cancelled()
                                    PeerDiscovery.advertise(applicationContext,preview.offer.session,bound) {
                                        stopped() || link.stopped(force = true)
                                    }
                                } else null
                            result = requireNotNull(prepared.executeAccept(
                                InetSocketAddress(local,port),remote,::stopped,announcement) {
                                runOnUiThread {
                                    if (admitted() && job === work && !work.cancelled.get()) {
                                        notice = getString(R.string.peer_transfer_listening,port)
                                        render()
                                    }
                                }
                            })
                            status = R.string.connect_staged
                        }
                    }
                } catch (_: StagedCopy.Cancelled) { status = R.string.peer_transfer_stopped }
                catch (_: Exception) { status = R.string.peer_transfer_failed }
                finally { work.session.getAndSet(null)?.close() }
                runOnUiThread {
                    if (!admitted() || job !== work) return@runOnUiThread
                    job = null; busy = false; transferring = false; saveSample = null
                    if (!hasNetwork() || link.stopped(force = true)) clearNetworkInventory()
                    // A terminal verified receipt remains useful even if
                    // Stop raced with the UI callback. Do not discard its
                    // metadata or describe a completed exchange as undone.
                    if (status == R.string.connect_staged)
                        result?.let { received = Received(it,preview.metadata); saveUnconfirmed = false }
                    val completed = status == R.string.connect_staged || status == R.string.peer_transfer_sent
                    notice = if (!completed && work.cancelled.get()) getString(R.string.connect_cancelled)
                        else getString(status) + (result?.let { "\n"+it.operationId } ?: "")
                    render()
                }
            }
        } catch (_: RejectedExecutionException) {
            work.stop(); job = null; busy = false; transferring = false; saveSample = null
            notice = getString(R.string.connect_busy); render()
        }
    }

    /** A separate local save action, never automatic publication after receive. */
    @Suppress("DEPRECATION")
    private fun chooseSave(copy: Received) {
        if (!admitted() || busy || received !== copy || saveUnconfirmed || pickerOpen || savePicker.busy) return
        try {
            val name = copy.metadata?.name ?: "recovered-"+copy.receipt.operationId+".bin"
            val mime = copy.metadata?.mime ?: "application/octet-stream"
            val request = SafNewDocumentExporter(applicationContext,AppCopyWorkspace.get(applicationContext))
                .createIntent(name,mime)
            if (!savePicker.begin(copy)) return
            pickerOpen = true
            startActivityForResult(request,PICK_SAVE)
        } catch (_: Exception) {
            pickerOpen = false; savePicker.clear()
            notice = getString(R.string.export_failed)
        }
        render()
    }

    @Deprecated("Platform picker bridge; no additional dependency")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (grant?.let { AppSensitiveSessions.epoch.current(it) } != true) {
            savePicker.clear(); pickerOpen = false; return
        }
        if (requestCode != PICK_SAVE || !pickerOpen ||
            !savePicker.receive(if (resultCode == RESULT_OK) data else null)) return
        pickerOpen = false
        pickerReturned = !active
        if (resultCode != RESULT_OK || data == null) notice = getString(R.string.export_picker_cancelled)
        if (admitted()) {
            val ready = savePicker.take()
            if (ready != null) saveReceived(ready.first,ready.second) else render()
        }
    }

    /** Existing sampled copy/readback progress, not a success indicator.
     * One queued main-thread callback at most; ignore stale owner results. */
    private fun progressObserver(work: Job): (TransferProgress) -> Unit {
        val queued = AtomicBoolean(false)
        val latest = AtomicReference<TransferSample?>(null)
        val rate = TransferRate()
        val sampler = TransferSampler(SystemClock::elapsedRealtime) { sample ->
            latest.set(rate.observe(sample,SystemClock.elapsedRealtime()))
            if (queued.compareAndSet(false,true)) {
                runOnUiThread {
                    queued.set(false)
                    val observed = latest.getAndSet(null) ?: return@runOnUiThread
                    if (!admitted() || job !== work || (!saving && !transferring) || work.cancelled.get()) return@runOnUiThread
                    saveSample = observed
                    showSaveProgress(observed)
                }
            }
        }
        return sampler::accept
    }

    private fun showSaveProgress(observed: TransferSample) {
        val sample = observed.progress
        val phase = getString(if (sample.pass == TransferPass.COPY) R.string.transfer_copy
            else R.string.transfer_verify)
        val bytes = android.text.format.Formatter.formatFileSize(this,sample.bytes)
        val total = sample.total?.let { android.text.format.Formatter.formatFileSize(this,it) }
        val status = if (total == null) getString(R.string.transfer_unknown,phase,bytes)
            else getString(R.string.transfer_known,phase,bytes,total)
        saveText?.text = observed.bytesPerSecond?.let {
            getString(R.string.transfer_rate,status,android.text.format.Formatter.formatFileSize(this,it))
        } ?: status
        saveBar?.apply {
            isIndeterminate = sample.percent == null
            sample.percent?.let { progress = it }
        }
    }

    private fun saveReceived(copy: Received, target: Intent) {
        if (!admitted() || busy || pickerOpen || received !== copy || saveUnconfirmed) return
        val epoch = grant ?: return
        val work = Job { admitted() && grant === epoch }
        job = work; busy = true; saving = true; saveSample = null
        notice = getString(R.string.connect_working)
        val observer = progressObserver(work)
        render()
        try {
            worker.execute {
                val saved = try {
                    work.check()
                    val stager = AppCopyWorkspace.get(applicationContext)
                    val mime = copy.metadata?.mime ?: "application/octet-stream"
                    SafNewDocumentExporter(applicationContext,stager)
                        .exportPrivateCreatedWithCancellation(copy.receipt,target,mime,work.signal,
                            work::stopped,observer)
                    true
                } catch (_: Exception) { false }
                runOnUiThread {
                    if (!admitted() || job !== work) return@runOnUiThread
                    job = null; busy = false; saving = false; saveSample = null
                    // A provider attempt may already have changed the journal
                    // or target. Reinspect via Recovery, never retry this UI's
                    // old receipt on a fresh destination.
                    saveUnconfirmed = !saved
                    if (saved) {
                        received = null
                        // A committed receipt is no longer an eligible
                        // verified-stage source; refresh before any new offer.
                        clearNetworkInventory()
                    }
                    // Confirmed publication takes precedence over a late
                    // stop request. An unconfirmed target may still remain.
                    notice = getString(if (saved) R.string.export_completed
                        else R.string.export_failed)
                    render()
                }
            }
        } catch (_: RejectedExecutionException) {
            work.stop(); job = null; busy = false; saving = false; saveSample = null
            notice = getString(R.string.connect_busy); render()
        }
    }

    private fun render() {
        if (!admitted()) return
        saveText = null; saveBar = null
        val network = hasNetwork()
        if (!network) clearNetworkInventory()
        renderedNetwork = network
        screen = Any()
        val owner = screen
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            val pad = (16*resources.displayMetrics.density).toInt()
            setOnApplyWindowInsetsListener { view,insets ->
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
        fun line(value: String, selectable: Boolean = false) {
            root.addView(TextView(this).apply {
                text = value; textSize = 16f; isSaveEnabled = false
                if (selectable) setTextIsSelectable(true)
            })
        }
        fun button(label: Int, enabled: Boolean = true, action: () -> Unit) {
            root.addView(Button(this).apply {
                text = getString(label); isEnabled = enabled
                setOnClickListener { if (admitted() && screen === owner) action() }
            })
        }
        fun localField(current: Inventory): EditText {
            val input = EditText(this).apply {
                hint = getString(R.string.peer_transfer_local_ip)
                setSingleLine(true); isSaveEnabled = false
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                filters = arrayOf(InputFilter.LengthFilter(16))
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                if (current.addresses.size == 1) setText(current.addresses[0].hostAddress)
            }
            root.addView(input)
            button(R.string.peer_transfer_choose_address,current.addresses.isNotEmpty()) {
                dialog = AlertDialog.Builder(this).setTitle(R.string.peer_transfer_choose_address)
                    .setItems(current.addresses.map { it.hostAddress ?: "" }.toTypedArray()) { _,which ->
                        if (admitted() && screen === owner && !busy)
                            current.addresses.getOrNull(which)?.let { input.setText(it.hostAddress) }
                    }.setNegativeButton(android.R.string.cancel,null).create().also { it.show() }
            }
            return input
        }
        fun field(label: Int, limit: Int, initial: String = "") = EditText(this).apply {
            hint = getString(label); setText(initial)
            isSaveEnabled = false; setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters = arrayOf(InputFilter.LengthFilter(limit+1))
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            root.addView(this)
        }
        line(getString(R.string.peer_transfer_title))
        line(getString(R.string.peer_transfer_notice))
        notice?.let { line(it,true) }
        val current = inventory
        // A received private copy is local data. Its explicit Save action
        // must not require a network grant, peer presence or fresh inventory.
        if (!busy && !pickerOpen && !savePicker.busy) received?.let { copy ->
            copy.metadata?.let { line(getString(R.string.peer_transfer_metadata,it.name,it.mime),true) }
            line(getString(R.string.peer_transfer_recovery_id,copy.receipt.operationId.toString()),true)
            line(getString(R.string.peer_transfer_local_save))
            if (saveUnconfirmed) line(getString(R.string.peer_transfer_recheck_recovery))
            else button(R.string.recovery_save) {
                confirm(getString(R.string.peer_transfer_save_confirm),requiresNetwork = false) { chooseSave(copy) }
            }
            button(R.string.peer_transfer_save_later) {
                confirm(getString(R.string.peer_transfer_save_later_confirm),requiresNetwork = false) {
                    if (received === copy) {
                        received = null
                        saveUnconfirmed = false
                        inventory = null
                        outgoing = null
                        notice = getString(R.string.peer_transfer_saved_for_later)
                        render()
                    }
                }
            }
        }
        // Picker and cancellation controls remain available even after the
        // network disappears. Never request network while local save is busy.
        if (pickerOpen || savePicker.busy) {
            line(getString(R.string.connect_working))
        } else if (busy) {
            line(getString(R.string.connect_working))
            if (saving || transferring) {
                if (transferring) line(getString(R.string.peer_transfer_progress_notice))
                saveText = TextView(this).apply {
                    setText(R.string.connect_working)
                    isSaveEnabled = false
                }.also { root.addView(it) }
                saveBar = ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    isIndeterminate = true
                    isSaveEnabled = false
                }.also { root.addView(it) }
                saveSample?.let(::showSaveProgress)
            }
            job?.let { work ->
                button(R.string.cancel_read,!work.cancelled.get()) {
                    work.stop(); notice = getString(R.string.connect_cancelling); render()
                }
            }
        } else if (received != null) {
            // Resolve the current receipt before offering another transfer.
            // Keep the verified copy in the private recovery inventory if
            // the user explicitly defers saving. No filesystem mutation.
        } else if (!network) {
            if (LocalNetworkAccess.needsRequest(this)) {
                line(getString(R.string.connect_local_permission_notice))
                button(R.string.connect_local_permission,!permissionPending) { requestLocalAccess() }
            } else line(getString(R.string.connect_offline))
        } else if (current == null) button(R.string.refresh) { refresh() }
        else {
            line(getString(R.string.peer_pairing_enrolled))
            line(current.peer,true)
            line(getString(R.string.peer_transfer_addresses),false)
            if (current.addresses.isEmpty()) line(getString(R.string.peer_transfer_no_address))
            else line(current.addresses.mapNotNull { it.hostAddress }.joinToString("\n"),true)
            button(R.string.refresh) { refresh() }
            val preview = outgoing
            if (preview == null) {
                button(R.string.peer_transfer_choose,current.copies.isNotEmpty()) {
                    val labels = current.copies.map { "${it.operationId} · ${it.evidence.bytes} B" }.toTypedArray()
                    dialog = AlertDialog.Builder(this).setTitle(R.string.peer_transfer_choose)
                        .setItems(labels) { _,which ->
                            if (admitted() && screen === owner && !busy) {
                                val copy = current.copies.getOrNull(which) ?: return@setItems
                                selectCopy(current,copy)
                                render()
                            }
                        }.setNegativeButton(android.R.string.cancel,null).create().also { it.show() }
                }
                if (current.copies.isEmpty()) line(getString(R.string.peer_transfer_no_copies))
                line(getString(R.string.peer_transfer_receive))
                val card = field(R.string.peer_transfer_card,PeerTransferCard.MAX_TEXT)
                val local = localField(current)
                val remote = field(R.string.peer_transfer_remote_ip,15)
                val port = field(R.string.peer_transfer_port,5,"47473")
                val announce = CheckBox(this).apply {
                    text = getString(R.string.peer_discovery_announce)
                    isSaveEnabled = false
                    isEnabled = PeerDiscovery.supported()
                }
                if (PeerDiscovery.supported()) root.addView(announce)
                button(R.string.peer_transfer_receive) {
                    val proposed = PeerTransferCard.decode(card.text.toString())
                    val address = PeerTransferCard.address(local.text.toString())
                    val sender = PeerTransferCard.address(remote.text.toString())
                    val number = PeerTransferCard.port(port.text.toString())
                    if (proposed == null || proposed.sender != current.peer || proposed.recipient != current.local ||
                        address == null || address !in current.addresses ||
                        sender == null || sender.isLoopbackAddress || number == null) {
                        // Keep the pasted card and endpoint fields intact for correction.
                        card.error = getString(R.string.peer_transfer_invalid)
                    } else {
                        val link = approvedLink(address) ?: return@button
                        if (!link.admitsRemote(sender)) {
                            remote.error = getString(R.string.peer_transfer_invalid)
                            return@button
                        }
                        val advertise = announce.isChecked && PeerDiscovery.supported()
                        val message = describe(proposed)+"\n"+getString(R.string.peer_transfer_receive_confirm,
                            address.hostAddress ?: "",sender.hostAddress ?: "",number) +
                            if (advertise) "\n"+getString(R.string.peer_discovery_notice) else ""
                        confirm(message) { transfer(proposed,null,address,sender,number,link,advertise) }
                    }
                }
            } else {
                line(describe(preview),true)
                line(getString(R.string.peer_transfer_share))
                line(requireNotNull(PeerTransferCard.encode(preview)),true)
                val local = localField(current)
                if (sendLocal.isNotEmpty()) local.setText(sendLocal)
                val remote = field(R.string.peer_transfer_remote_ip,15,sendRemote)
                val port = field(R.string.peer_transfer_port,5,sendPort)
                if (PeerDiscovery.supported()) button(R.string.peer_discovery_find) {
                    val selected = PeerTransferCard.address(local.text.toString())
                    if (selected == null || selected !in current.addresses) {
                        local.error = getString(R.string.peer_transfer_invalid)
                    } else {
                        sendLocal = local.text.toString()
                        sendRemote = remote.text.toString()
                        sendPort = port.text.toString()
                        findReceiver(preview,selected)
                    }
                }
                button(R.string.peer_transfer_send) {
                    val sourceAddress = PeerTransferCard.address(local.text.toString())
                    val address = PeerTransferCard.address(remote.text.toString())
                    val number = PeerTransferCard.port(port.text.toString())
                    val receipt = current.copies.firstOrNull { it.operationId == preview.offer.scope.stageId }
                    if (sourceAddress == null || sourceAddress !in current.addresses ||
                        address == null || address.isLoopbackAddress || number == null || receipt == null) {
                        remote.error = getString(R.string.peer_transfer_invalid)
                    } else {
                        val link = approvedLink(sourceAddress) ?: return@button
                        if (!link.admitsRemote(address)) {
                            remote.error = getString(R.string.peer_transfer_invalid)
                            return@button
                        }
                        confirm(describe(preview)+"\n"+getString(R.string.peer_transfer_send_confirm,
                            sourceAddress.hostAddress ?: "",address.hostAddress ?: "",number)) {
                            transfer(preview,receipt,sourceAddress,address,number,link)
                        }
                    }
                }
                button(android.R.string.cancel) { outgoing = null; render() }
            }
        }
        button(R.string.connect_close) { savePicker.clear(); job?.stop(); finish() }
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(root) })
    }

    override fun onPause() {
        active = false
        dialog?.dismiss(); dialog = null
        if (busy) screen = Any()
        job?.stop()
        // An idle public preview may survive a brief app switch for manual card
        // sharing. An active operation never continues in the background.
        if (busy) { retire(); finish() }
        super.onPause()
    }

    override fun onDestroy() {
        AppSensitiveSessions.remove(globalRevoke)
        retire()
        super.onDestroy()
    }
}
