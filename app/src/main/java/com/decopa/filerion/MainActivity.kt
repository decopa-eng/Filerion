package com.decopa.filerion

import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.text.TextUtils
import android.text.Editable
import android.text.TextWatcher
import android.text.InputFilter
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.AdapterView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.RedactedDiagnostics
import com.decopa.filerion.core.admitListingDelivery
import com.decopa.filerion.core.DisplayLabel
import com.decopa.filerion.core.FolderTrail
import com.decopa.filerion.core.TreeReadScope
import com.decopa.filerion.core.FolderShortcuts
import com.decopa.filerion.core.PinnedFolders
import com.decopa.filerion.core.RecentPreviews
import com.decopa.filerion.core.FolderAddress
import com.decopa.filerion.core.ExplorerTabs
import com.decopa.filerion.core.WorkspaceViewPreset
import com.decopa.filerion.core.RootViewPreset
import com.decopa.filerion.core.FolderViewSettings
import com.decopa.filerion.storage.SafScopedReader
import com.decopa.filerion.core.ExplorerSelection
import com.decopa.filerion.core.SelectionMatch
import com.decopa.filerion.core.BatchCopyPolicy
import com.decopa.filerion.core.BatchCopyStatus
import com.decopa.filerion.core.BatchStagePlan
import com.decopa.filerion.core.BatchRunHistory
import com.decopa.filerion.core.BatchSaveSession
import com.decopa.filerion.core.BatchRenamePolicy
import com.decopa.filerion.core.BatchRenameReview
import com.decopa.filerion.core.BatchRenameStatus
import com.decopa.filerion.core.DuplicateReport
import com.decopa.filerion.core.FileChecksum
import com.decopa.filerion.core.SplitManifestPreview
import com.decopa.filerion.core.SplitManifestExport
import com.decopa.filerion.core.SplitManifestImport
import com.decopa.filerion.core.SplitMerge
import com.decopa.filerion.core.ChecksumManifest
import com.decopa.filerion.core.StagedCopy
import com.decopa.filerion.core.StagedCopyEvidence
import com.decopa.filerion.storage.SafChecksumReader
import com.decopa.filerion.storage.SafSplitManifestReader
import com.decopa.filerion.core.StorageAnalysis
import com.decopa.filerion.core.SubtreeAnalysis
import com.decopa.filerion.core.FolderCopyPlan
import com.decopa.filerion.core.SubtreeSearch
import com.decopa.filerion.core.FolderTextSearch
import com.decopa.filerion.core.DirectoryListing
import com.decopa.filerion.core.CleanupReview
import com.decopa.filerion.core.RecoveryCleanup
import com.decopa.filerion.core.NameSimilarity
import com.decopa.filerion.core.AutomationPreview
import com.decopa.filerion.core.StorageKind
import com.decopa.filerion.storage.SafDuplicateScanner
import com.decopa.filerion.core.ExplorerPanes
import com.decopa.filerion.core.PanePair
import com.decopa.filerion.core.PaneObservation
import com.decopa.filerion.core.ExplorerTab
import com.decopa.filerion.core.peerPickerHint
import android.view.KeyEvent
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import com.decopa.filerion.core.FolderSelection
import com.decopa.filerion.core.FolderPickerPolicy
import com.decopa.filerion.core.SinglePickerResult
import android.provider.DocumentsContract
import android.content.pm.PackageManager
import android.os.Process
import com.decopa.filerion.core.EntryView
import com.decopa.filerion.core.EntryOrder
import com.decopa.filerion.core.EntryFilter
import com.decopa.filerion.core.EntryProperties
import com.decopa.filerion.core.EntryKind
import com.decopa.filerion.core.FolderSummary
import com.decopa.filerion.core.ExternalViewPolicy
import com.decopa.filerion.core.LocalSharePolicy
import com.decopa.filerion.core.ScopedCopyIntent
import com.decopa.filerion.core.GzipExtraction
import com.decopa.filerion.core.JpegScrub
import com.decopa.filerion.core.PngScrub
import com.decopa.filerion.storage.AppPngScrub
import com.decopa.filerion.storage.AppJpegScrub
import com.decopa.filerion.core.DestinationNamePolicy
import com.decopa.filerion.core.TarArchive
import com.decopa.filerion.core.TarMember
import com.decopa.filerion.storage.AppTarArchive
import com.decopa.filerion.storage.AppGzipExtraction
import com.decopa.filerion.storage.SafLocalShare
import com.decopa.filerion.core.ExportPolicy
import com.decopa.filerion.core.ExportSourceScope
import com.decopa.filerion.core.ExportPickerSession
import com.decopa.filerion.core.ExportRequestCodes
import com.decopa.filerion.core.MergeSourceExclusion
import com.decopa.filerion.core.PrivateStageReceipt
import com.decopa.filerion.core.TransferProgress
import com.decopa.filerion.core.TransferPass
import com.decopa.filerion.core.TransferSampler
import com.decopa.filerion.core.TransferRate
import com.decopa.filerion.core.TransferSample
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import android.widget.ProgressBar
import android.os.SystemClock
import com.decopa.filerion.core.RecoveryCandidate
import com.decopa.filerion.core.RecoveryInventory
import com.decopa.filerion.core.CopyPhase
import com.decopa.filerion.core.ConditionalMove
import com.decopa.filerion.core.ConditionalPublication
import com.decopa.filerion.storage.AppCopyWorkspace
import com.decopa.filerion.storage.SafCopyImporter
import com.decopa.filerion.storage.SafNewDocumentExporter
import java.util.UUID
import com.decopa.filerion.core.ImagePreviewPolicy
import com.decopa.filerion.core.PlainTextPreview
import com.decopa.filerion.core.SubtitlePreview
import com.decopa.filerion.core.CsvPreview
import com.decopa.filerion.core.JsonPreview
import com.decopa.filerion.core.PreviewFind
import com.decopa.filerion.core.BinaryPreview
import com.decopa.filerion.core.BinarySearch
import com.decopa.filerion.core.HexPreview
import com.decopa.filerion.core.SqliteHeader
import com.decopa.filerion.core.SqliteHeaderPreview
import com.decopa.filerion.core.WaveHeaderPreview
import com.decopa.filerion.core.FlacStreamInfoPreview
import com.decopa.filerion.core.ApkLayout
import com.decopa.filerion.core.ArchivePreviewObservation
import com.decopa.filerion.core.ZipMemberView
import com.decopa.filerion.core.ZipExtractionPolicy
import com.decopa.filerion.core.ZipMemberTextPolicy
import com.decopa.filerion.core.ZipCreation
import com.decopa.filerion.storage.AppZipCreation
import com.decopa.filerion.core.ApkLayoutPreview
import com.decopa.filerion.core.OfficePackagePreview
import com.decopa.filerion.core.DocxTextPreview
import com.decopa.filerion.core.OfficePartTextPreview
import com.decopa.filerion.core.EpubTextPreview
import com.decopa.filerion.core.AudioPreviewPolicy
import com.decopa.filerion.storage.AppAudioPreview
import com.decopa.filerion.core.GitHeadPreview
import com.decopa.filerion.core.GitLooseObject
import com.decopa.filerion.core.GitPackedRefsPreview
import com.decopa.filerion.core.TextPreview
import com.decopa.filerion.core.TextDraft
import com.decopa.filerion.core.TextDraftPolicy
import com.decopa.filerion.core.TextTemplate
import com.decopa.filerion.core.BoundedEdit
import com.decopa.filerion.core.DraftReplaceSession
import com.decopa.filerion.core.DraftExport
import com.decopa.filerion.storage.SafDraftReader
import com.decopa.filerion.core.ZipPreviewPolicy
import com.decopa.filerion.core.ZipMember
import com.decopa.filerion.storage.AppZipPreview
import com.decopa.filerion.storage.SafExternalViewer
import com.decopa.filerion.storage.SafImageReader
import com.decopa.filerion.storage.AppPdfPreview
import com.decopa.filerion.storage.PdfObservation
import com.decopa.filerion.core.PdfPreviewPolicy
import com.decopa.filerion.storage.ImageObservation
import com.decopa.filerion.storage.SafTextReader
import com.decopa.filerion.storage.SafSubtitleReader
import com.decopa.filerion.storage.SafCsvReader
import com.decopa.filerion.storage.SafJsonReader
import com.decopa.filerion.storage.SafBinaryReader
import com.decopa.filerion.storage.SafSqliteHeaderReader
import com.decopa.filerion.storage.SafGitHeadReader
import com.decopa.filerion.core.ListingFailure
import com.decopa.filerion.core.RequestEpoch
import com.decopa.filerion.core.ExplorerCredentialGate
import com.decopa.filerion.storage.SafRootReader
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Scoped source browser and explicit single-file new-document export. */
class MainActivity : Activity() {
    private val backgroundColor = Color.rgb(11, 21, 37)
    private val foregroundColor = Color.rgb(239, 245, 255)
    private val muted = Color.rgb(167, 184, 207)
    private val accent = Color.rgb(118, 185, 255)
    private val epoch = RequestEpoch()
    private val worker = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue<Runnable>(1))
    private val cancellationWorker = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue<Runnable>(1))
    private val tabs = ExplorerTabs<Uri>()
    private val folderShortcuts = FolderShortcuts()
    private val recentPreviews = RecentPreviews()
    private val diagnostics = RedactedDiagnostics()
    private val selection = ExplorerSelection()
    private val panes = ExplorerPanes()
    private var passiveResult: PaneObservation<Uri>? = null
    private fun panePair(): PanePair? = panes.reconcile(tabs.active?.id, tabs.tabs.map { it.id })
    private val tree: Uri? get() = tabs.active?.root
    private val trail: FolderTrail get() = tabs.active?.trail ?: FolderTrail.root()
    private val filter: String get() = tabs.active?.filter.orEmpty()
    private val order: EntryOrder get() = tabs.active?.order ?: EntryOrder.NAME_ASC
    private val type: EntryFilter get() = tabs.active?.type ?: EntryFilter.ALL
    private var volumeGeneration: Any = Any()
    private val storageSession = com.decopa.filerion.core.StorageSessionGeneration()
    private var volumeWatchSession: Any? = null
    private var volumeDialog: AlertDialog? = null
    private var stopVolumeWatch: (() -> Unit)? = null
    private var openNewTab = false
    private var rememberPickedRoot = false
    private var result: DirectoryResult? = null
    private var loading = false
    private var previewLoading = false
    private var scanLoading = false
    private var externalLoading = false
    private var pickerOpen = false
    private var folderPickerNotice: Int? = null
    private var message: Int? = null
    private var active = false
    private var explorerGate = ExplorerCredentialGate(true,SystemClock::elapsedRealtime)
    private var lockNotice: Int? = null
    private var signal: CancellationSignal? = null
    private var task: Future<*>? = null
    private var removeBackCallback: (() -> Unit)? = null
    // Capture consent is foreground-only, never persisted or restored.
    private var screenCaptureAllowed = false
    private var propertiesDialog: AlertDialog? = null
        set(value) {
            if (!screenCaptureAllowed)
                value?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            field = value
        }

    private fun protectScreen() {
        screenCaptureAllowed = false
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        propertiesDialog?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun changeScreenCapture() {
        if (!active || loading || pickerOpen || exportSession.busy || propertiesDialog != null) return
        if (screenCaptureAllowed) {
            protectScreen()
            render()
            return
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.screen_capture_allow)
            .setMessage(R.string.screen_capture_confirm)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.screen_capture_allow,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumePrivateDialog(dialog) {
                screenCaptureAllowed = true
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                render()
            }
        }
    }
    private data class PendingExport(val receipt: PrivateStageReceipt, val authority: String?,
                                     val sourceId: String?, val mime: String,
                                     val mergeSources: MergeSourceExclusion? = null,
                                     val mergeRoot: Uri? = null,
                                     val sourceScope: ExportSourceScope<Uri>? = null,
                                     val recoveryExclusion: MergeSourceExclusion? = null,
                                     val batchTicket: BatchSaveSession.Ticket? = null,
                                     val folderExclusions: Set<String> = emptySet()) {
        init {
            require(recoveryExclusion == null || (recoveryExclusion.count == 1 &&
                authority == null && mergeSources == null && sourceScope == null))
            require((authority == null) == (sourceId == null))
            require(folderExclusions.isEmpty() || (authority != null && batchTicket == null &&
                folderExclusions.size <= BatchStagePlan.MAX_ITEMS &&
                folderExclusions.all { MergeSourceExclusion.validFingerprint(it) }))
            require(batchTicket == null || (authority != null && batchTicket.receipt == receipt &&
                batchTicket.entry.documentId == sourceId && batchTicket.entry.mimeType == mime))
            require((mergeSources == null) == (mergeRoot == null))
            require(mergeSources == null || authority == null)
            require((authority != null || mergeSources != null) == (sourceScope != null))
            if (authority != null) {
                require(sourceScope?.root?.authority == authority)
                require(sourceScope?.containsOnly(requireNotNull(sourceId)) == true)
            }
            if (mergeSources != null) {
                require(sourceScope?.root == mergeRoot)
                require(sourceScope?.size == mergeSources.count)
            }
        }
    }
    private data class ActiveBatch(val tabId: Long,val saves: BatchSaveSession)
    private var batchPublication: ActiveBatch? = null
    private val exportSession = ExportPickerSession<PendingExport, Intent>()
    private val recoveryCheckSession = ExportPickerSession<RecoveryCandidate, Intent>()
    private var copyClipboard: ScopedCopyIntent<Uri>? = null
    private var pickerRequestCodes = ExportRequestCodes()
    private var exportLoading = false
    private var transferText: TextView? = null
    private var transferBar: ProgressBar? = null

    private fun transferObserver(token: Any): (TransferProgress) -> Unit {
        val queued = AtomicBoolean(false)
        val latest = AtomicReference<TransferSample?>(null)
        val rate = TransferRate()
        val sampler = TransferSampler(SystemClock::elapsedRealtime) { sample ->
            latest.set(rate.observe(sample, SystemClock.elapsedRealtime()))
            if (queued.compareAndSet(false, true)) {
                runOnUiThread {
                    queued.set(false)
                    val observed = latest.getAndSet(null) ?: return@runOnUiThread
                    val currentSample = observed.progress
                    if (!active || !epoch.isCurrent(token) || !exportLoading || recoveryLoading) return@runOnUiThread
                    val phase = getString(if (currentSample.pass == TransferPass.COPY)
                        R.string.transfer_copy else R.string.transfer_verify)
                    val bytes = android.text.format.Formatter.formatFileSize(this, currentSample.bytes)
                    val total = currentSample.total?.let { android.text.format.Formatter.formatFileSize(this, it) }
                    val status = if (total == null) getString(R.string.transfer_unknown, phase, bytes)
                        else getString(R.string.transfer_known, phase, bytes, total)
                    transferText?.text = observed.bytesPerSecond?.let {
                        getString(R.string.transfer_rate, status,
                            android.text.format.Formatter.formatFileSize(this, it))
                    } ?: status
                    transferBar?.apply {
                        isIndeterminate = currentSample.percent == null
                        currentSample.percent?.let { progress = it }
                    }
                }
            }
        }
        return sampler::accept
    }
    private var batchPauseRequest: AtomicBoolean? = null
    private var batchStopRequest: AtomicBoolean? = null
    private var recoveryLoading = false
    private var exportNotice: Int? = null

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            this.text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        protectScreen()
        val locked = explorerLockPersistenceUncertain || try {
            getSharedPreferences("explorer_lock_v1",MODE_PRIVATE).getBoolean("locked",false)
        } catch (_: RuntimeException) { true }
        explorerGate = ExplorerCredentialGate(locked,SystemClock::elapsedRealtime)
        if (locked) com.decopa.filerion.storage.AppSensitiveSessions.revoke()
        pickerRequestCodes = ExportRequestCodes(savedInstanceState?.getInt(
            PICKER_NEXT_CODE,ExportRequestCodes.LAST+1) ?: ExportRequestCodes.FIRST)
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        // No receipt, URI, source identity, or pending picker is restored.
        outState.putInt(PICKER_NEXT_CODE,pickerRequestCodes.nextUnused)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        active = true
        resumeExplorer()
    }

    private fun resumeExplorer() {
        if (!active || explorerGate.locked) {
            render()
            return
        }
        volumeGeneration = Any()
        // Keep observing through our own picker/background transitions.
        // No background polling or worker is created. On destruction the
        // listener is removed; API29 uses system media lifecycle broadcasts.
        if (volumeWatchSession == null) {
            val watchSession = Any()
            volumeWatchSession = watchSession
            stopVolumeWatch = try {
                com.decopa.filerion.storage.AndroidVolumeCatalog(applicationContext).watch {
                    if (volumeWatchSession === watchSession) invalidateStorageSession()
                }
            } catch (_: RuntimeException) { null }
            if (stopVolumeWatch == null) volumeWatchSession = null
        }
        val ready = exportSession.take()
        val review = recoveryCheckSession.take()
        if (ready != null) performExport(ready.first, ready.second)
        else if (review != null) performRecoveryReview(review.first,review.second)
        else if (tree != null && !pickerOpen) load() else render()
    }

    override fun onPause() {
        // Reprotect before clearing/dismissing any visible derivative.
        protectScreen()
        active = false
        volumeGeneration = Any()
        volumeDialog = null
        copyClipboard = null
        folderShortcuts.clear()
        recentPreviews.endSession()
        if (recoveryLoading) exportNotice = R.string.recovery_failed
        else if (exportLoading) exportNotice = R.string.export_interrupted
        cancelQuery(keepBatch = pickerOpen && exportSession.busy &&
            batchPublication?.saves?.awaiting == true)
        result = null
        render()
        super.onPause()
    }

    private fun persistExplorerLock(locked: Boolean): Boolean {
        // SharedPreferences may change its in-process view even when disk
        // persistence fails. Keep recreation fail-closed in this process.
        val saved = try {
            getSharedPreferences("explorer_lock_v1",MODE_PRIVATE).edit().putBoolean("locked",locked).commit()
        } catch (_: RuntimeException) { false }
        explorerLockPersistenceUncertain = !saved
        return saved
    }

    private fun secureDevice(): Boolean = try {
        getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
    } catch (_: RuntimeException) { false }

    private fun lockExplorer() {
        if (!active || explorerGate.locked || loading || pickerOpen ||
            exportSession.busy || recoveryCheckSession.busy || propertiesDialog != null) return
        if (!secureDevice()) {
            folderPickerNotice = R.string.explorer_lock_needs_credential
            render()
            return
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.explorer_lock_title)
            .setMessage(R.string.explorer_lock_confirm)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.explorer_lock_title,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumePrivateDialog(dialog) {
                if (!secureDevice()) {
                    folderPickerNotice = R.string.explorer_lock_needs_credential
                    render()
                    return@consumePrivateDialog
                }
                // Persist before exposing a locked UI. A failed write still
                // locks this instance but is explicitly not restart protection.
                val saved = explorerGate.lock(::persistExplorerLock)
                com.decopa.filerion.storage.AppSensitiveSessions.revoke()
                protectScreen()
                storageSession.invalidate()
                cancelQuery()
                stopVolumeObservation()
                pickerRequestCodes.clear()
                exportSession.clear()
                recoveryCheckSession.clear()
                pickerOpen = false
                openNewTab = false
                rememberPickedRoot = false
                copyClipboard = null
                folderShortcuts.clear()
                recentPreviews.endSession()
                tabs.clear()
                panes.setEnabled(false,null,emptyList())
                result = null
                message = null
                folderPickerNotice = null
                exportNotice = null
                lockNotice = if (saved) null else R.string.explorer_lock_save_failed
                render()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun unlockExplorer() {
        if (!active || !explorerGate.locked || explorerGate.awaiting) return
        val intent = try {
            val keyguard = getSystemService(KeyguardManager::class.java)
            if (keyguard?.isDeviceSecure == true)
                keyguard.createConfirmDeviceCredentialIntent(getString(R.string.explorer_unlock_title),
                    getString(R.string.explorer_unlock_description))
            else null
        } catch (_: RuntimeException) { null }
        if (intent == null) {
            lockNotice = R.string.explorer_lock_needs_credential
            render()
            return
        }
        val request = pickerRequestCodes.allocate()
        if (request == null || !explorerGate.begin(request)) {
            pickerRequestCodes.clear()
            lockNotice = R.string.explorer_unlock_failed
            render()
            return
        }
        lockNotice = null
        render()
        try { startActivityForResult(intent,request) }
        catch (_: RuntimeException) {
            explorerGate.abandon()
            pickerRequestCodes.clear()
            lockNotice = R.string.explorer_unlock_failed
            render()
        }
    }

    private fun clearDeniedListing() {
        batchPublication = null
        copyClipboard = null
        tabs.active?.let { folderShortcuts.clearTab(it.id); recentPreviews.clearTab(it.id); tabs.clearDeniedFilters(it) }
        selection.end()
        passiveResult = null
        result = null
    }

    private fun cancelQuery(keepBatch: Boolean = false) {
        diagnostics.clear()
        batchPauseRequest = null
        batchStopRequest = null
        if (!keepBatch) batchPublication = null
        selection.end()
        passiveResult = null
        propertiesDialog?.dismiss()
        propertiesDialog = null
        epoch.invalidate()
        task?.cancel(true)
        // A cancelled provider may still finish late; its result cannot pass the epoch check.
        val previous = signal
        signal = null
        task = null
        worker.purge()
        loading = false
        previewLoading = false
        scanLoading = false
        externalLoading = false
        exportLoading = false
        recoveryLoading = false
        if (previous != null) {
            // Remote cancellation must not block the UI. If a provider stalls,
            // cancellation remains best effort; epoch invalidation is authoritative.
            try {
                cancellationWorker.execute { previous.cancel() }
            } catch (_: RejectedExecutionException) {
                // No extra worker or unbounded queue is created.
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun pick(newTab: Boolean = false,initialHint: Uri? = null,remember: Boolean = false) {
        if (!active || pickerOpen || exportLoading || exportSession.busy ||
            (newTab && !tabs.canOpen)) return
        val requestCode = pickerRequestCodes.allocate()
        if (requestCode == null) {
            folderPickerNotice = R.string.picker_unavailable
            render()
            return
        }
        cancelQuery()
        openNewTab = newTab
        rememberPickedRoot = remember
        // Keep the existing root/trail/filter until a valid replacement is accepted.
        // The old listing is never reused after the picker.
        result = null
        message = null
        folderPickerNotice = null
        pickerOpen = true
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (remember) addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                if (initialHint != null) putExtra(DocumentsContract.EXTRA_INITIAL_URI,initialHint)
            }, requestCode)
        } catch (_: SecurityException) {
            pickerOpen = false
            folderPickerNotice = R.string.access_denied
        } catch (_: RuntimeException) {
            pickerOpen = false
            folderPickerNotice = R.string.picker_unavailable
        }
        if (!pickerOpen) {
            pickerRequestCodes.clear()
            openNewTab = false
            rememberPickedRoot = false
        }
        if (!pickerOpen && active && tree != null) load() else render()
    }

    private fun showPersistedTrees() {
        if (!active || loading || pickerOpen || exportSession.busy) return
        propertiesDialog?.dismiss()
        val token = epoch.begin()
        loading = true
        folderPickerNotice = null
        render()
        try {
            task = worker.submit {
                val snapshot = try {
                    com.decopa.filerion.storage.SafPersistedTrees(applicationContext).observe()
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token)) return@runOnUiThread
                    task = null
                    loading = false
                    if (snapshot == null) {
                        folderPickerNotice = R.string.persisted_tree_unavailable
                        render()
                    } else {
                        render()
                        showPersistedTreeSnapshot(snapshot)
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            folderPickerNotice = R.string.persisted_tree_unavailable
            render()
        }
    }

    private fun persistedTreeLabel(row: com.decopa.filerion.core.PersistedTreeGrants.Row<Uri>): String =
        DisplayLabel.safe(row.root.authority.orEmpty()).take(100)+" / "+
            DisplayLabel.safe(DocumentsContract.getTreeDocumentId(row.root)).take(180)

    private fun showPersistedTreeSnapshot(snapshot: com.decopa.filerion.core.PersistedTreeGrants.Snapshot<Uri>) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16),dp(12),dp(16),dp(12))
        }
        content.addView(TextView(this).apply {
            text = getString(R.string.persisted_tree_notice)+
                (if (!snapshot.complete) "\n"+getString(R.string.persisted_tree_partial) else "")
            isSaveEnabled = false
        })
        val dialog = AlertDialog.Builder(this).setTitle(R.string.persisted_tree_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(android.R.string.ok,null).create()
        content.addView(Button(this).apply {
            setText(R.string.persisted_tree_choose)
            setOnClickListener { consumePrivateDialog(dialog) { pick(remember=true) } }
        })
        if (snapshot.rows.isEmpty()) content.addView(TextView(this).apply {
            text = getString(R.string.persisted_tree_empty)
        })
        for ((index,row) in snapshot.rows.withIndex()) {
            val label = getString(R.string.persisted_tree_row,index+1,persistedTreeLabel(row),
                getString(if (row.read) R.string.persisted_tree_read else R.string.persisted_tree_no_read),
                getString(if (row.write) R.string.persisted_tree_write else R.string.persisted_tree_no_write))
            content.addView(TextView(this).apply { text = label; isSaveEnabled = false })
            if (row.read) {
                content.addView(Button(this).apply {
                    setText(R.string.persisted_tree_open)
                    setOnClickListener { consumePrivateDialog(dialog) { persistedTreeAction(row,false) } }
                })
                content.addView(Button(this).apply {
                    setText(R.string.persisted_tree_forget)
                    setOnClickListener { consumePrivateDialog(dialog) { confirmForgetTree(row) } }
                })
            }
        }
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun confirmForgetTree(row: com.decopa.filerion.core.PersistedTreeGrants.Row<Uri>) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val dialog = AlertDialog.Builder(this).setTitle(R.string.persisted_tree_forget)
            .setMessage(getString(R.string.persisted_tree_forget_confirm,persistedTreeLabel(row)))
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.persisted_tree_forget,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumePrivateDialog(dialog) { persistedTreeAction(row,true) }
        }
    }

    private fun persistedTreeAction(row: com.decopa.filerion.core.PersistedTreeGrants.Row<Uri>,
                                    forget: Boolean) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        // Explicit forget closes matching tabs before releasing the OS grant.
        // A transient grant may survive; never reuse the old snapshots.
        if (forget) {
            cancelQuery()
            copyClipboard = null
            for (tab in tabs.tabs.filter { it.root == row.root }) {
                folderShortcuts.clearTab(tab.id)
                recentPreviews.clearTab(tab.id)
                tabs.close(tab.id)
            }
            result = null
            passiveResult = null
        }
        val expected = tabs.active
        val token = epoch.begin()
        loading = true
        folderPickerNotice = null
        render()
        try {
            task = worker.submit {
                val ok = try {
                    val manager = com.decopa.filerion.storage.SafPersistedTrees(applicationContext)
                    if (forget) manager.forgetRead(row) else manager.mayOpen(row)
                } catch (_: Exception) { false }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== expected) return@runOnUiThread
                    task = null
                    loading = false
                    if (forget) {
                        folderPickerNotice = if (ok) R.string.persisted_tree_forgotten
                            else R.string.persisted_tree_unavailable
                        if (tree != null) load() else render()
                    } else if (ok && isGrantedTree(row.root)) {
                        cancelQuery()
                        expected?.let { folderShortcuts.clearTab(it.id); recentPreviews.clearTab(it.id) }
                        copyClipboard = null
                        if (tabs.replaceRoot(row.root)) {
                            result = null
                            message = null
                            load()
                        } else {
                            folderPickerNotice = R.string.tab_limit
                            render()
                        }
                    } else {
                        folderPickerNotice = R.string.persisted_tree_unavailable
                        render()
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            folderPickerNotice = R.string.persisted_tree_unavailable
            if (forget && tree != null) load() else render()
        }
    }

    /**
     * A volume callback does not identify the backing volume of a tree URI.
     * Conservatively close every live tree and invalidate in-flight picker
     * authority. Do not revoke saved OS grants, delete private stages, or
     * replay an uncertain publication. Explicit re-selection is required.
     */
    private fun invalidateStorageSession() {
        storageSession.invalidate()
        volumeGeneration = Any()
        val affected = tabs.tabs.isNotEmpty() || pickerOpen || loading || exportSession.busy ||
            recoveryCheckSession.busy || propertiesDialog != null
        if (!affected) return
        val interrupted = exportLoading || exportSession.busy
        val recoveryInterrupted = recoveryLoading || recoveryCheckSession.busy
        cancelQuery()
        volumeDialog = null
        pickerRequestCodes.clear()
        exportSession.clear()
        recoveryCheckSession.clear()
        pickerOpen = false
        openNewTab = false
        rememberPickedRoot = false
        copyClipboard = null
        folderShortcuts.clear()
        recentPreviews.endSession()
        tabs.clear()
        panes.setEnabled(false,null,emptyList())
        result = null
        message = null
        folderPickerNotice = R.string.storage_session_changed
        if (interrupted) exportNotice = R.string.export_interrupted
        else if (recoveryInterrupted) exportNotice = R.string.recovery_failed
        if (active) render()
    }

    private fun stopVolumeObservation() {
        volumeWatchSession = null
        volumeGeneration = Any()
        volumeDialog = null
        val stop = stopVolumeWatch
        stopVolumeWatch = null
        try { stop?.invoke() } catch (_: RuntimeException) { }
    }

    private fun showStorageVolumes() {
        if (!active || loading || pickerOpen || exportSession.busy || propertiesDialog != null) return
        val generation = volumeGeneration
        val token = epoch.begin()
        loading = true
        folderPickerNotice = null
        render()
        try {
            task = worker.submit {
                val snapshot = try {
                    com.decopa.filerion.storage.AndroidVolumeCatalog(applicationContext).observe(generation)
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token)) return@runOnUiThread
                    task = null
                    loading = false
                    if (generation !== volumeGeneration || snapshot == null) {
                        folderPickerNotice = if (generation !== volumeGeneration) R.string.volume_changed
                            else R.string.volume_unavailable
                        render()
                    } else {
                        render()
                        showVolumeSnapshot(snapshot,generation)
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            folderPickerNotice = R.string.volume_unavailable
            render()
        }
    }

    private fun showVolumeSnapshot(snapshot: com.decopa.filerion.core.VolumeCatalog.Snapshot<Uri>,
                                   generation: Any) {
        if (!active || loading || pickerOpen || exportSession.busy || generation !== volumeGeneration) return
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16),dp(12),dp(16),dp(12))
        }
        content.addView(TextView(this).apply {
            text = getString(R.string.volume_notice) +
                (if (!snapshot.complete) "\n"+getString(R.string.volume_partial) else "") +
                (if (stopVolumeWatch == null) "\n"+getString(R.string.volume_no_watch) else "")
            isSaveEnabled = false
        })
        if (snapshot.rows.isEmpty()) content.addView(TextView(this).apply {
            text = getString(R.string.volume_empty)
        })
        val dialog = AlertDialog.Builder(this).setTitle(R.string.volume_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(android.R.string.ok,null).create()
        for ((index,row) in snapshot.rows.withIndex()) {
            val state = when (row.state) {
                com.decopa.filerion.core.VolumeCatalog.State.MOUNTED -> R.string.volume_mounted
                com.decopa.filerion.core.VolumeCatalog.State.READ_ONLY -> R.string.volume_read_only
                com.decopa.filerion.core.VolumeCatalog.State.UNAVAILABLE -> R.string.volume_not_mounted
                com.decopa.filerion.core.VolumeCatalog.State.UNKNOWN -> R.string.volume_state_unknown
            }
            val kind = if (row.primary) R.string.volume_primary
                else if (row.removable) R.string.volume_removable else R.string.volume_other
            val label = DisplayLabel.safe(row.label).take(128).ifBlank { getString(R.string.unknown_name) }
            content.addView(Button(this).apply {
                text = getString(R.string.volume_row,index+1,label,getString(kind),getString(state))
                isEnabled = row.selectable
                isSaveEnabled = false
                setOnClickListener {
                    consumePrivateDialog(dialog) {
                        val selected = snapshot.select(row,volumeGeneration)
                        if (selected == null) {
                            folderPickerNotice = R.string.volume_changed
                            render()
                        } else pick(initialHint=selected.hint)
                    }
                }
            })
        }
        propertiesDialog = dialog
        volumeDialog = dialog
        dialog.setOnDismissListener {
            if (volumeDialog === dialog) volumeDialog = null
            if (propertiesDialog === dialog) propertiesDialog = null
        }
        dialog.show()
    }

    private fun isGrantedTree(uri: Uri): Boolean = try {
        uri.scheme == "content" && !uri.authority.isNullOrBlank() &&
            DocumentsContract.isTreeUri(uri) &&
            DocumentsContract.getTreeDocumentId(uri).let { it.isNotBlank() && it.length <= 4096 } &&
            uri == DocumentsContract.buildTreeDocumentUri(requireNotNull(uri.authority),
                DocumentsContract.getTreeDocumentId(uri)) &&
            checkUriPermission(uri, Process.myPid(), Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
    } catch (_: RuntimeException) { false }

    /** Local folder-scope observation at listing delivery and use. No
     * provider call on the UI thread and no grant lease assertion. */
    private fun listingGrantsPresent(root: Uri, folderTrail: FolderTrail): Boolean = try {
        val scope = TreeReadScope.resolve(DocumentsContract.getTreeDocumentId(root),
            folderTrail.currentId,folderTrail.parentId)
        scope != null && scope.grantsPresent({ isGrantedTree(root) }) { id ->
            val uri = DocumentsContract.buildDocumentUriUsingTree(root,id)
            checkUriPermission(uri,Process.myPid(),Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
        }
    } catch (_: RuntimeException) { false }

    /** Fast local grant recheck at result delivery. The worker already
     * verified containment and metadata; this does not query the provider
     * on the UI thread or claim an atomic permission lease. */
    private fun previewGrantsPresent(root: Uri, parentId: String?, entry: DirectoryEntry): Boolean = try {
        val scope = TreeReadScope.resolve(DocumentsContract.getTreeDocumentId(root),
            entry.documentId,parentId)
        scope != null && scope.grantsPresent({ isGrantedTree(root) }) { id ->
            val uri = DocumentsContract.buildDocumentUriUsingTree(root,id)
            checkUriPermission(uri,Process.myPid(),Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
        }
    } catch (_: RuntimeException) { false }

    @Deprecated("Platform activity result bridge; no external runtime dependency")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (explorerGate.owns(requestCode)) {
            val exact = pickerRequestCodes.consume(requestCode)
            val success = explorerGate.complete(requestCode,
                exact && resultCode == RESULT_OK && secureDevice(),::persistExplorerLock)
            if (success) com.decopa.filerion.storage.AppSensitiveSessions.unlockAfterCredential()
            lockNotice = if (success) null else R.string.explorer_unlock_failed
            // The credential result can be delivered before or after
            // onResume. Resume normal observation only when foreground.
            if (active && success) resumeExplorer() else render()
            return
        }
        if (explorerGate.locked) return
        // A single allocator serves both picker types. Only the live
        // outstanding launch can consume its code; a stale result cannot
        // reach either the folder or the export branch.
        if (!pickerOpen || !pickerRequestCodes.consume(requestCode)) return
        if (recoveryCheckSession.busy) {
            if (!recoveryCheckSession.receive(if (resultCode == RESULT_OK) data else null)) return
            pickerOpen = false
            if (resultCode != RESULT_OK || data == null) exportNotice = R.string.recovery_review_cancelled
            if (active) {
                val review = recoveryCheckSession.take()
                if (review != null) performRecoveryReview(review.first,review.second)
                else if (tree != null && result == null) load() else render()
            } else render()
            return
        }
        if (exportSession.busy) {
            val accepted = exportSession.receive(if (resultCode == RESULT_OK) data else null)
            if (!accepted) return
            pickerOpen = false
            if (resultCode != RESULT_OK || data == null) {
                batchPublication?.saves?.cancelPicker()
                exportNotice = R.string.export_picker_cancelled
            }
            if (active) {
                val ready = exportSession.take()
                if (ready != null) performExport(ready.first, ready.second)
                else if (tree != null && result == null) load() else render()
            } else render()
            return
        }
        pickerOpen = false
        val createTab = openNewTab
        val remember = rememberPickedRoot
        openNewTab = false
        rememberPickedRoot = false
        result = null
        val readGranted = ((data?.flags ?: 0) and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0
        val candidate = if (resultCode == RESULT_OK) {
            val clip = data?.clipData
            SinglePickerResult.resolve(data?.data,clip?.itemCount) { clip?.getItemAt(0)?.uri }
        } else null
        when (val selection = FolderPickerPolicy.resolve(resultCode == RESULT_OK, candidate,
            readGranted, ::isGrantedTree)) {
            is FolderSelection.Selected -> {
                if (!createTab) tabs.active?.let { folderShortcuts.clearTab(it.id); recentPreviews.clearTab(it.id) }
                val changed = if (createTab) tabs.open(selection.root) else tabs.replaceRoot(selection.root)
                message = null
                folderPickerNotice = if (!changed) R.string.tab_limit else if (remember) {
                    val saved = try {
                        com.decopa.filerion.storage.SafPersistedTrees(applicationContext)
                            .remember(selection.root,true,data?.flags ?: 0)
                    } catch (_: Exception) { false }
                    if (saved) R.string.persisted_tree_saved else R.string.persisted_tree_save_failed
                } else null
            }
            FolderSelection.Cancelled -> folderPickerNotice = R.string.picker_cancelled
            FolderSelection.Denied -> folderPickerNotice = R.string.access_denied
        }
        if (active && tree != null) load() else render()
    }

    private fun load() {
        val selected = tree ?: return
        if (!active || loading || pickerOpen || exportSession.busy) return
        val selectedTrail = trail
        val tabId = tabs.active?.id ?: return
        val peerId = panePair()?.other(tabId)
        val peer = tabs.tabs.firstOrNull { it.id == peerId }
        passiveResult = null
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        result = null
        message = null
        render()
        val reader = SafRootReader(applicationContext)
        try {
            task = worker.submit {
                val listing = reader.list(selected, cancellation, selectedTrail.currentId, selectedTrail.parentId)
                if (peer != null && !cancellation.isCanceled && !Thread.currentThread().isInterrupted) {
                    // Present the active result while the secondary provider is still being read.
                    // Keep the same cancellable worker and block source operations until it finishes.
                    runOnUiThread {
                        if (active && epoch.isCurrent(token) && tabs.active?.id == tabId &&
                            tree == selected && trail === selectedTrail) {
                            val delivered = admitListingDelivery(listing,listingGrantsPresent(selected,selectedTrail),result)
                            if (delivered == DirectoryResult.Failure(ListingFailure.DENIED))
                                tabs.active?.let { folderShortcuts.clearTab(it.id); recentPreviews.clearTab(it.id); tabs.clearDeniedFilters(it) }
                            recentPreviews.observeListing(tabId,selectedTrail,delivered)
                            result = delivered
                            render()
                        }
                    }
                }
                val other = if (peer != null && !cancellation.isCanceled && !Thread.currentThread().isInterrupted) {
                    PaneObservation(peer, reader.list(peer.root, cancellation, peer.trail.currentId, peer.trail.parentId))
                } else null
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active?.id != tabId ||
                        tree != selected || trail !== selectedTrail) return@runOnUiThread
                    loading = false
                    signal = null
                    task = null
                    val delivered = admitListingDelivery(listing,listingGrantsPresent(selected,selectedTrail),result)
                    if (delivered == DirectoryResult.Failure(ListingFailure.DENIED))
                        tabs.active?.let { folderShortcuts.clearTab(it.id); recentPreviews.clearTab(it.id); tabs.clearDeniedFilters(it) }
                    recentPreviews.observeListing(tabId,selectedTrail,delivered)
                    result = delivered
                    passiveResult = other?.takeIf { read ->
                        panePair()?.other(tabId) == read.tab.id &&
                            read.matches(tabs.tabs.firstOrNull { it.id == read.tab.id })
                    }?.let { read ->
                        val admitted = admitListingDelivery(read.listing,listingGrantsPresent(read.tab.root,read.tab.trail))
                        recentPreviews.observeListing(read.tab.id,read.tab.trail,admitted)
                        if (admitted == DirectoryResult.Failure(ListingFailure.DENIED)) {
                            folderShortcuts.clearTab(read.tab.id)
                            recentPreviews.clearTab(read.tab.id)
                            tabs.clearDeniedFilters(read.tab)?.let { PaneObservation(it,admitted) }
                        } else read
                    }
                    render()
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            message = R.string.provider_unavailable
            render()
        }
    }

    private fun allowScopedSnapshot(tab: ExplorerTab<Uri>, snapshot: DirectoryResult.Entries): Boolean {
        if (!active || loading || pickerOpen || exportSession.busy ||
            tabs.active !== tab || result !== snapshot || tree != tab.root) return false
        val expected = try {
            val authority = tab.root.authority
            val rootId = DocumentsContract.getTreeDocumentId(tab.root)
            if (authority == null) null else com.decopa.filerion.core.TreeListingIdentity(
                authority,rootId,tab.trail.currentId ?: rootId,tab.trail.parentId ?: rootId)
        } catch (_: RuntimeException) { null }
        if (expected != null && snapshot.treeIdentity == expected &&
            listingGrantsPresent(tab.root,tab.trail)) return true
        propertiesDialog?.dismiss()
        propertiesDialog = null
        clearDeniedListing()
        message = R.string.access_denied
        render()
        return false
    }

    /** A displayed row is not read authority. Check the exact current
     * observation and local parent/target grants before exposing properties
     * or admitting a new action. The worker still verifies live containment. */
    private fun allowScopedEntry(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,
                                 entry: DirectoryEntry): Boolean {
        if (!allowScopedSnapshot(tab,snapshot) ||
            !DirectoryListing.containsUniqueRow(entry,snapshot)) return false
        if (previewGrantsPresent(tab.root,tab.trail.currentId,entry)) return true
        propertiesDialog?.dismiss()
        propertiesDialog = null
        clearDeniedListing()
        message = R.string.access_denied
        render()
        return false
    }

    private fun consumeScopedDialog(dialog: AlertDialog, tab: ExplorerTab<Uri>,
                                    snapshot: DirectoryResult.Entries, action: () -> Unit) {
        if (propertiesDialog !== dialog || !dialog.isShowing || !allowScopedSnapshot(tab,snapshot)) return
        dialog.dismiss()
        action()
    }

    private fun showRecentPreviews(tab: ExplorerTab<Uri>, snapshot: DirectoryResult.Entries) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        fun currentRows(): List<DirectoryEntry> = recentPreviews.visible(tab.id,tab.trail,snapshot) {
            previewGrantsPresent(tab.root,tab.trail.currentId,it)
        }
        val rows = currentRows()
        if (!allowScopedSnapshot(tab,snapshot)) return
        propertiesDialog?.dismiss()
        lateinit var listDialog: AlertDialog
        val builder = AlertDialog.Builder(this).setTitle(R.string.recent_previews)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(if (recentPreviews.enabled) R.string.recent_disable else R.string.recent_enable,null)
        if (recentPreviews.enabled) builder.setNeutralButton(R.string.recent_clear,null)
        if (rows.isEmpty()) builder.setMessage(getString(if (recentPreviews.enabled)
            R.string.recent_empty else R.string.recent_disabled))
        else {
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12),dp(8),dp(12),dp(8))
                addView(TextView(this@MainActivity).apply { text = getString(R.string.recent_notice) })
                addView(ListView(this@MainActivity).apply {
                    adapter = ArrayAdapter(this@MainActivity,android.R.layout.simple_list_item_1,
                        rows.map { DisplayLabel.safe(it.displayName).take(240) })
                    isSaveEnabled = false
                    setOnItemClickListener { _,_,index,_ ->
                        val row = rows.getOrNull(index) ?: return@setOnItemClickListener
                        val current = propertiesDialog ?: return@setOnItemClickListener
                        // The listener must belong to this exact view's dialog.
                        if (!current.isShowing || listDialog !== current) return@setOnItemClickListener
                        consumeScopedDialog(current,tab,snapshot) {
                            if (currentRows().any { it === row } && allowScopedSnapshot(tab,snapshot))
                                showProperties(row,snapshot)
                            else if (allowScopedSnapshot(tab,snapshot)) {
                                message = R.string.access_denied
                                render()
                            }
                        }
                    }
                },LinearLayout.LayoutParams(-1,dp(240)))
            }
            builder.setView(content)
        }
        val dialog = builder.create()
        listDialog = dialog
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) {
                recentPreviews.setRecording(!recentPreviews.enabled)
                showRecentPreviews(tab,snapshot)
            }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) {
                recentPreviews.clear()
                showRecentPreviews(tab,snapshot)
            }
        }
    }

    private fun showVideoSubtitlePicker(entry: DirectoryEntry,snapshot: DirectoryResult.Entries,
                                        tab: ExplorerTab<Uri>,encoding: SubtitlePreview.Encoding) {
        if (!allowScopedSnapshot(tab,snapshot) || !AudioPreviewPolicy.videoEligible(entry,snapshot)) return
        val candidates = snapshot.entries.filter { SubtitlePreview.playbackEligible(it,snapshot) }
        if (candidates.isEmpty()) return
        propertiesDialog?.dismiss()
        lateinit var dialog: AlertDialog
        dialog = AlertDialog.Builder(this).setTitle(R.string.video_choose_srt)
            .setItems(candidates.mapIndexed { index,row ->
                "${index+1}. " + DisplayLabel.safe(row.displayName).take(240)
            }.toTypedArray()) { _,index ->
                val subtitle = candidates.getOrNull(index) ?: return@setItems
                consumeScopedDialog(dialog,tab,snapshot) {
                    preview(entry,snapshot,mode=PreviewMode.VIDEO,videoSubtitle=subtitle,subtitleEncoding=encoding)
                }
            }.setNegativeButton(android.R.string.cancel,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun providerHintsText(entry: DirectoryEntry,snapshot: DirectoryResult.Entries): String {
        val observation = com.decopa.filerion.core.ProviderCapabilityRegistry.observe(entry,snapshot)
            ?: return getString(R.string.provider_hints_unknown)
        fun assess(operation: com.decopa.filerion.core.ProviderCapabilityRegistry.Operation) =
            observation.assess(operation,snapshot,true)
        val rows = listOf(R.string.provider_op_write to com.decopa.filerion.core.ProviderCapabilityRegistry.Operation.WRITE,
            R.string.provider_op_create to com.decopa.filerion.core.ProviderCapabilityRegistry.Operation.CREATE,
            R.string.provider_op_rename to com.decopa.filerion.core.ProviderCapabilityRegistry.Operation.RENAME,
            R.string.provider_op_copy to com.decopa.filerion.core.ProviderCapabilityRegistry.Operation.COPY,
            R.string.provider_op_move to com.decopa.filerion.core.ProviderCapabilityRegistry.Operation.MOVE,
            R.string.provider_op_delete to com.decopa.filerion.core.ProviderCapabilityRegistry.Operation.DELETE,
            R.string.provider_op_remove to com.decopa.filerion.core.ProviderCapabilityRegistry.Operation.REMOVE)
        val lines = rows.map { (label,operation) ->
            getString(R.string.provider_hint_row,getString(label),getString(when (assess(operation).hint) {
                com.decopa.filerion.core.ProviderFlagHint.NOT_ADVERTISED -> R.string.provider_hint_not_advertised
                com.decopa.filerion.core.ProviderFlagHint.ADVERTISED_UNQUALIFIED -> R.string.provider_hint_advertised
                else -> R.string.provider_hint_unknown
            }))
        }
        val representation = listOf(R.string.provider_op_raw_read to com.decopa.filerion.core.ProviderCapabilityRegistry.Operation.RAW_READ,
            R.string.provider_op_typed_export to com.decopa.filerion.core.ProviderCapabilityRegistry.Operation.TYPED_EXPORT).map { (label,operation) ->
            getString(R.string.provider_hint_row,getString(label),getString(when (assess(operation).state) {
                com.decopa.filerion.core.ProviderCapabilityRegistry.State.CONDITIONAL -> R.string.provider_cap_conditional
                com.decopa.filerion.core.ProviderCapabilityRegistry.State.UNSUPPORTED -> R.string.provider_cap_unsupported
                else -> R.string.provider_hint_unknown
            }))
        }
        return (listOf(getString(R.string.provider_hints_notice))+representation+lines).joinToString("\n")
    }

    private fun showProperties(entry: DirectoryEntry, snapshot: DirectoryResult.Entries) {
        val tab = tabs.active ?: return
        if (!allowScopedEntry(tab,snapshot,entry)) return
        val properties = EntryProperties.from(entry, snapshot) ?: return
        val unknown = getString(R.string.metadata_unknown)
        val kind = getString(when (properties.kind) {
            EntryKind.FOLDER -> R.string.folder
            EntryKind.FILE -> R.string.kind_file
            EntryKind.UNKNOWN -> R.string.metadata_unknown
        })
        val size = properties.bytes?.let {
            getString(R.string.property_bytes, it)
        } ?: unknown
        val modified = properties.modifiedMillis?.let {
            android.text.format.DateFormat.getDateFormat(this).format(java.util.Date(it)) + " " +
                android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(it))
        } ?: unknown
        val description = listOf(
            getString(R.string.property_name, properties.name),
            getString(R.string.property_kind, kind),
            getString(R.string.property_mime, properties.mime ?: unknown),
            getString(R.string.property_size, size),
            getString(R.string.property_modified, modified),
            getString(R.string.property_snapshot_notice),
            providerHintsText(entry,snapshot)
        ).joinToString("\n\n")
        propertiesDialog?.dismiss()
        if (entry.virtualDocument == true) {
            val virtualDialog = AlertDialog.Builder(this).setTitle(R.string.properties)
                .setMessage(description+"\n\n"+getString(R.string.virtual_document_notice))
                .setPositiveButton(android.R.string.ok,null)
                .setNeutralButton(R.string.virtual_document_choose,null).create()
            propertiesDialog = virtualDialog
            virtualDialog.setOnDismissListener { if (propertiesDialog === virtualDialog) propertiesDialog = null }
            virtualDialog.show()
            virtualDialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                consumeScopedDialog(virtualDialog,tab,snapshot) { discoverVirtualFormats(tab,snapshot,entry) }
            }
            return
        }
        lateinit var dialog: AlertDialog
        fun runAction(action: () -> Unit) {
            if (propertiesDialog !== dialog || !dialog.isShowing ||
                !allowScopedEntry(tab,snapshot,entry)) return
            dialog.dismiss()
            action()
        }
        val builder = AlertDialog.Builder(this)
            .setTitle(R.string.properties)
            .setPositiveButton(android.R.string.ok, null)
        val neutralMode = when {
            PlainTextPreview.eligible(entry,snapshot) -> PreviewMode.TEXT
            ImagePreviewPolicy.eligible(entry,snapshot) -> PreviewMode.IMAGE
            PdfPreviewPolicy.eligible(entry,snapshot) -> PreviewMode.PDF
            DocxTextPreview.eligible(entry,snapshot) -> PreviewMode.DOCX_TEXT
            OfficePartTextPreview.eligible(entry,snapshot) -> PreviewMode.OFFICE_TEXT
            EpubTextPreview.eligible(entry,snapshot) -> PreviewMode.EPUB_TEXT
            AudioPreviewPolicy.eligible(entry,snapshot) -> PreviewMode.AUDIO
            AudioPreviewPolicy.videoEligible(entry,snapshot) -> PreviewMode.VIDEO
            ZipPreviewPolicy.eligible(entry,snapshot) -> PreviewMode.ZIP
            TarArchive.eligible(entry,snapshot) -> PreviewMode.TAR
            else -> null
        }
        when (neutralMode) {
            PreviewMode.TEXT -> builder.setNeutralButton(R.string.preview_text,null)
            PreviewMode.IMAGE -> builder.setNeutralButton(R.string.preview_image,null)
            PreviewMode.PDF -> builder.setNeutralButton(R.string.preview_pdf,null)
            PreviewMode.DOCX_TEXT -> builder.setNeutralButton(R.string.docx_text_title,null)
            PreviewMode.OFFICE_TEXT -> builder.setNeutralButton(R.string.office_text_title,null)
            PreviewMode.EPUB_TEXT -> builder.setNeutralButton(R.string.epub_text_title,null)
            PreviewMode.AUDIO -> builder.setNeutralButton(R.string.audio_preview_title,null)
            PreviewMode.VIDEO -> builder.setNeutralButton(R.string.video_preview_title,null)
            PreviewMode.ZIP -> builder.setNeutralButton(R.string.preview_zip,null)
            PreviewMode.TAR -> builder.setNeutralButton(R.string.tar_preview_title,null)
            else -> Unit
        }
        val canOpenExternal = ExternalViewPolicy.eligible(entry,snapshot)
        if (canOpenExternal) builder.setNegativeButton(R.string.open_external,null)
        // Keep metadata and all actions on one scrolling surface.
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16),dp(12),dp(16),dp(12))
            addView(TextView(this@MainActivity).apply {
                text = description
                isSaveEnabled = false
            })
            if (LocalSharePolicy.mime(listOf(entry),snapshot) != null) addView(Button(this@MainActivity).apply {
                setText(R.string.share_local)
                setOnClickListener { runAction { confirmLocalShare(tab,snapshot,listOf(entry)) } }
            })
            if (GzipExtraction.eligible(entry,snapshot)) addView(Button(this@MainActivity).apply {
                setText(R.string.gzip_extract_title)
                setOnClickListener { runAction { confirmGzipExtraction(entry,snapshot,tab) } }
            })
            if (JpegScrub.eligible(entry,snapshot)) addView(Button(this@MainActivity).apply {
                setText(R.string.jpeg_scrub_title)
                setOnClickListener { runAction { confirmJpegScrub(entry,snapshot,tab) } }
            })
            if (PngScrub.eligible(entry,snapshot)) addView(Button(this@MainActivity).apply {
                setText(R.string.png_scrub_title)
                setOnClickListener { runAction { confirmJpegScrub(entry,snapshot,tab,png=true) } }
            })
            if (entry.isDirectory && snapshot.complete) addView(Button(this@MainActivity).apply {
                setText(R.string.folder_copy_plan)
                setOnClickListener { runAction { scanFolderCopyPlan(tab,snapshot,entry) } }
            })
            val canChecksum = FileChecksum.eligible(entry,snapshot)
            val canExport = ExportPolicy.eligible(entry,snapshot)
            if (canExport) addView(Button(this@MainActivity).apply {
                setText(R.string.clipboard_copy)
                setOnClickListener { runAction { rememberCopy(tab,snapshot,entry) } }
            })
            val canSubtitle = SubtitlePreview.eligible(entry,snapshot)
            if (AudioPreviewPolicy.videoEligible(entry,snapshot) &&
                snapshot.entries.any { SubtitlePreview.playbackEligible(it,snapshot) }) {
                addView(Button(this@MainActivity).apply {
                    setText(R.string.video_with_srt_utf8)
                    setOnClickListener { runAction {
                        showVideoSubtitlePicker(entry,snapshot,tab,SubtitlePreview.Encoding.UTF8)
                    } }
                })
                addView(Button(this@MainActivity).apply {
                    setText(R.string.video_with_srt_windows1254)
                    setOnClickListener { runAction {
                        showVideoSubtitlePicker(entry,snapshot,tab,SubtitlePreview.Encoding.WINDOWS1254)
                    } }
                })
            }
            if (PlainTextPreview.literalSourceEligible(entry,snapshot)) addView(Button(this@MainActivity).apply {
                text = getString(R.string.literal_source_preview_title)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.LITERAL_SOURCE) } }
            })
            if (PlainTextPreview.eligible(entry,snapshot) || PlainTextPreview.literalSourceEligible(entry,snapshot))
                addView(Button(this@MainActivity).apply {
                    setText(R.string.utf16_preview_title)
                    setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.UTF16_TEXT) } }
                })
            if (JsonPreview.eligible(entry,snapshot)) addView(Button(this@MainActivity).apply {
                text = getString(R.string.json_preview_title)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.JSON) } }
            })
            if (CsvPreview.eligible(entry,snapshot)) {
                addView(Button(this@MainActivity).apply {
                    text = getString(R.string.csv_preview_comma)
                    setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.CSV) } }
                })
                addView(Button(this@MainActivity).apply {
                    text = getString(R.string.csv_preview_semicolon)
                    setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.CSV_SEMICOLON) } }
                })
            }
            if (canChecksum) addView(Button(this@MainActivity).apply {
                text = getString(R.string.checksum_title)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.CHECKSUM) } }
            })
            if (WorkspaceViewPreset.eligible(entry,snapshot)) addView(Button(this@MainActivity).apply {
                text = getString(R.string.workspace_views_import)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.WORKSPACE_PRESET) } }
            })
            if (SplitManifestImport.eligible(entry,snapshot)) addView(Button(this@MainActivity).apply {
                text = getString(R.string.split_import_title)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.SPLIT_IMPORT) } }
            })
            if (SplitManifestPreview.eligible(entry,snapshot)) addView(Button(this@MainActivity).apply {
                text = getString(R.string.split_manifest_title)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.SPLIT_MANIFEST) } }
            })
            if (canSubtitle) addView(Button(this@MainActivity).apply {
                text = getString(R.string.subtitle_preview_utf8)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.SUBTITLE) } }
            })
            if (canSubtitle) addView(Button(this@MainActivity).apply {
                text = getString(R.string.subtitle_preview_windows1254)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.SUBTITLE_WINDOWS1254) } }
            })
            if (GitLooseObject.expectedId(entry,snapshot,tab.trail) != null) addView(Button(this@MainActivity).apply {
                text = getString(R.string.git_object_title)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.GIT_OBJECT) } }
            })
            if (GitPackedRefsPreview.eligible(entry,snapshot,tab.trail)) addView(Button(this@MainActivity).apply {
                text = getString(R.string.git_packed_refs_title)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.GIT_PACKED_REFS) } }
            })
            if (GitHeadPreview.looseRefName(entry,snapshot,tab.trail) != null) addView(Button(this@MainActivity).apply {
                text = getString(R.string.git_loose_ref_title)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.GIT_LOOSE_REF) } }
            })
            if (GitHeadPreview.eligible(entry,snapshot)) addView(Button(this@MainActivity).apply {
                text = getString(R.string.git_head_title)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.GIT_HEAD) } }
            })
            if (OfficePackagePreview.kind(entry,snapshot) != null) addView(Button(this@MainActivity).apply {
                text = getString(R.string.office_package_title)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.OFFICE_PACKAGE) } }
            })
            if (ApkLayoutPreview.eligible(entry,snapshot)) addView(Button(this@MainActivity).apply {
                text = getString(R.string.apk_layout_title)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.APK) } }
            })
            if (FlacStreamInfoPreview.eligible(entry,snapshot)) addView(Button(this@MainActivity).apply {
                text = getString(R.string.flac_header_title)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.FLAC_HEADER) } }
            })
            if (WaveHeaderPreview.eligible(entry,snapshot)) addView(Button(this@MainActivity).apply {
                text = getString(R.string.wave_header_title)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.WAVE_HEADER) } }
            })
            if (SqliteHeaderPreview.eligible(entry,snapshot)) addView(Button(this@MainActivity).apply {
                text = getString(R.string.sqlite_header_title)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.SQLITE) } }
            })
            if (BinaryPreview.eligible(entry,snapshot)) addView(Button(this@MainActivity).apply {
                text = getString(R.string.hex_preview_title)
                setOnClickListener { runAction { preview(entry,snapshot,mode=PreviewMode.HEX) } }
            })
            if (TextDraftPolicy.eligible(entry, snapshot)) addView(Button(this@MainActivity).apply {
                text = getString(R.string.draft_open)
                setOnClickListener { runAction { preview(entry, snapshot, mode = PreviewMode.DRAFT) } }
            })
            if (canExport) addView(Button(this@MainActivity).apply {
                text = getString(R.string.export_copy)
                setOnClickListener { runAction { confirmCopy(entry,snapshot) } }
            })
            if (canExport && peerTransferAvailable()) addView(Button(this@MainActivity).apply {
                text = getString(R.string.peer_send_local)
                setOnClickListener { runAction { confirmCopy(entry,snapshot,peerTransfer=true) } }
            })
        }
        builder.setView(ScrollView(this).apply { addView(content) })
        dialog = builder.create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        if (neutralMode != null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            runAction { preview(entry,snapshot,mode=neutralMode) }
        }
        if (canOpenExternal) dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
            runAction { confirmExternal(entry,snapshot) }
        }
    }

    private fun confirmClearPreviewFiles() {
        if (!active || loading || pickerOpen || exportSession.busy || propertiesDialog != null) return
        val dialog = AlertDialog.Builder(this).setTitle(R.string.preview_cleanup_title)
            .setMessage(R.string.preview_cleanup_confirm)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.preview_cleanup_title,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumePrivateDialog(dialog) { clearPreviewFiles() }
        }
    }

    private fun clearPreviewFiles() {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportNotice = null
        render()
        try {
            task = worker.submit {
                val context = applicationContext
                var removed = 0
                var failed = false
                val actions = listOf<() -> Boolean>(
                    { AppAudioPreview.clearDisposable(context) { cancellation.isCanceled } },
                    { AppPdfPreview.clearDisposable(context) { cancellation.isCanceled } },
                    { AppZipPreview.clearDisposable(context) { cancellation.isCanceled } })
                for (action in actions) {
                    if (cancellation.isCanceled || Thread.currentThread().isInterrupted) {
                        failed = true
                        break
                    }
                    try { if (action()) removed++ }
                    catch (_: Exception) { failed = true }
                    if (Thread.currentThread().isInterrupted) {
                        failed = true
                        break
                    }
                }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token)) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportNotice = when {
                        cancellation.isCanceled || failed -> R.string.preview_cleanup_incomplete
                        removed > 0 -> R.string.preview_cleanup_removed
                        else -> R.string.preview_cleanup_empty
                    }
                    render()
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.preview_cleanup_incomplete
            render()
        }
    }

    private fun manageRecovery(candidate: RecoveryCandidate? = null) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportLoading = true
        recoveryLoading = true
        exportNotice = null
        render()
        try {
            task = worker.submit {
                var discardConfirmed = false
                val inventory = try {
                    val stager = AppCopyWorkspace.get(applicationContext)
                    if (candidate != null) {
                        stager.discardRecovery(candidate) { cancellation.isCanceled }
                        discardConfirmed = true
                    }
                    stager.recoveryInventory { cancellation.isCanceled }
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token)) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportLoading = false
                    recoveryLoading = false
                    exportNotice = when {
                        discardConfirmed && inventory == null -> R.string.recovery_removed_refresh_failed
                        inventory == null -> R.string.recovery_failed
                        discardConfirmed -> R.string.recovery_removed
                        else -> null
                    }
                    render()
                    if (inventory != null) showRecovery(inventory)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.recovery_failed
            render()
        }
    }

    // Recovery copies are app-private; this admission requires the exact
    // displayed dialog, not a SAF grant unrelated to the private workspace.
    private fun consumePrivateDialog(dialog: AlertDialog, action: () -> Unit) {
        if (!active || loading || pickerOpen || exportSession.busy ||
            propertiesDialog !== dialog || !dialog.isShowing) return
        dialog.dismiss()
        action()
    }

    private fun showRecovery(inventory: RecoveryInventory) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val summary = getString(R.string.recovery_summary,
            android.text.format.Formatter.formatFileSize(this, inventory.regularBytes),
            inventory.regularEntries, inventory.protectedEntries)
        val builder = AlertDialog.Builder(this).setTitle(R.string.recovery_title)
            .setPositiveButton(android.R.string.ok, null)
        val candidates = inventory.candidates + inventory.externalReviews
        val bulkOffered = RecoveryCleanup.offered(inventory)
        lateinit var listDialog: AlertDialog
        builder.setNegativeButton(R.string.mutation_recovery_review,null)
        if (inventory.protectedJournalCount > 0) {
            builder.setNeutralButton(getString(R.string.recovery_protected_journals,inventory.protectedJournalCount)) { _,_ ->
                // A dialog action may be delivered after replacement; use the
                // same private-dialog admission as all other recovery actions.
                consumePrivateDialog(listDialog) { showProtectedRecoveryJournals(inventory) }
            }
        }
        if (candidates.isEmpty()) {
            builder.setMessage(summary + "\n\n" + getString(R.string.recovery_none))
        } else {
            val labels = candidates.map {
                val state = when (it.checkpoint.progress.phase) {
                    CopyPhase.PUBLISHING, CopyPhase.UNRESOLVED -> R.string.recovery_review_uncertain
                    CopyPhase.COMMITTED -> R.string.recovery_committed
                    CopyPhase.CANCELLED -> R.string.recovery_phase_cancelled
                    else -> R.string.recovery_unpublished
                }
                getString(R.string.recovery_row, it.checkpoint.id.toString(),
                    android.text.format.Formatter.formatFileSize(this, it.bytes), getString(state))
            }.toTypedArray()
            val options = if (bulkOffered.isEmpty()) labels else
                arrayOf(getString(R.string.recovery_bulk_review)) + labels
            builder.setTitle(getString(R.string.recovery_title) + "\n" + summary)
            builder.setItems(options) { _, index ->
                if (bulkOffered.isNotEmpty() && index == 0) {
                    consumePrivateDialog(listDialog) { chooseRecoveryCleanup(inventory) }
                    return@setItems
                }
                val candidate = candidates.getOrNull(index - if (bulkOffered.isEmpty()) 0 else 1)
                    ?: return@setItems
                consumePrivateDialog(listDialog) {
                    if (candidate in inventory.externalReviews) confirmRecoveryReview(candidate)
                    else showRecoveryActions(candidate)
                }
            }
        }
        propertiesDialog?.dismiss()
        val dialog = builder.create()
        listDialog = dialog
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
            consumePrivateDialog(dialog) { chooseMutationRecovery() }
        }
    }

    private fun chooseRecoveryCleanup(inventory: RecoveryInventory) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val offered = RecoveryCleanup.offered(inventory)
        if (offered.isEmpty()) return
        val selected = BooleanArray(offered.size)
        val labels = offered.map {
            getString(R.string.recovery_row,it.checkpoint.id.toString(),
                android.text.format.Formatter.formatFileSize(this,it.bytes),
                getString(if (it.checkpoint.progress.phase == CopyPhase.COMMITTED)
                    R.string.move_recovery_committed else R.string.recovery_phase_cancelled))
        }.toTypedArray()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.recovery_bulk_review)
            .setMultiChoiceItems(labels,selected) { _,index,checked -> selected[index] = checked }
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.recovery_bulk_confirm,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            val chosen = offered.filterIndexed { index,_ -> selected[index] }
            val plan = RecoveryCleanup.create(inventory,chosen) ?: return@setOnClickListener
            consumePrivateDialog(dialog) { confirmRecoveryCleanup(plan,chosen) }
        }
    }

    private fun confirmRecoveryCleanup(plan: RecoveryCleanup,chosen: List<RecoveryCandidate>) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val body = getString(R.string.recovery_bulk_warning,chosen.size) + "\n\n" +
            chosen.joinToString("\n") { it.checkpoint.id.toString() }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.recovery_bulk_confirm)
            .setMessage(body).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.recovery_remove,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumePrivateDialog(dialog) { executeRecoveryCleanup(plan) }
        }
    }

    private fun executeRecoveryCleanup(plan: RecoveryCleanup) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        recoveryLoading = true
        exportNotice = null
        render()
        try {
            task = worker.submit {
                val outcomes = try {
                    plan.execute(AppCopyWorkspace.get(applicationContext)) { cancellation.isCanceled }
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token)) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    recoveryLoading = false
                    exportNotice = if (outcomes == null) R.string.recovery_failed else null
                    render()
                    if (outcomes != null) showRecoveryCleanupResults(outcomes)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.recovery_failed
            render()
        }
    }

    private fun showRecoveryCleanupResults(outcomes: List<RecoveryCleanup.Outcome>) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val labels = outcomes.map { row ->
            row.candidate.checkpoint.id.toString() + "\n" + getString(when (row.state) {
                RecoveryCleanup.State.REMOVED -> R.string.recovery_bulk_removed
                RecoveryCleanup.State.ALREADY_ABSENT -> R.string.recovery_bulk_absent
                RecoveryCleanup.State.UNCONFIRMED -> R.string.recovery_failed
                RecoveryCleanup.State.CANCELLED -> R.string.batch_stage_cancelled
                RecoveryCleanup.State.NOT_ATTEMPTED -> R.string.batch_stage_not_attempted
            })
        }.toTypedArray()
        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.recovery_bulk_result,
                outcomes.count { it.state == RecoveryCleanup.State.REMOVED },outcomes.size))
            .setItems(labels,null).setPositiveButton(android.R.string.ok,null)
            .setNeutralButton(R.string.recovery_title,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            consumePrivateDialog(dialog) { manageRecovery() }
        }
    }

    private fun chooseMutationRecovery() {
        if (!active || loading || pickerOpen || exportSession.busy) return
        lateinit var dialog: AlertDialog
        dialog = AlertDialog.Builder(this).setTitle(R.string.mutation_recovery_review)
            .setItems(arrayOf(getString(R.string.move_recovery_review),
                getString(R.string.publication_recovery_review),getString(R.string.batch_history_title))) { _,index ->
                if (index in 0..2) consumePrivateDialog(dialog) {
                    if (index == 2) inspectBatchHistory() else inspectMutationRecovery(index == 1)
                }
            }.setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun inspectBatchHistory() {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        recoveryLoading = true
        exportNotice = null
        render()
        try {
            task = worker.submit {
                val review = try {
                    AppCopyWorkspace.inspectBatches(applicationContext) { cancellation.isCanceled }
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token)) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    recoveryLoading = false
                    exportNotice = if (review == null) R.string.mutation_recovery_unavailable else null
                    render()
                    if (review != null) showBatchHistory(review)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.mutation_recovery_unavailable
            render()
        }
    }

    private fun showBatchHistory(review: BatchRunHistory.Review,offset: Int = 0) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val page = review.rows.drop(offset).take(32)
        val labels = page.map { row ->
            row.id.toString() + "\n" + getString(when (row.phase) {
                BatchRunHistory.Phase.RUNNING -> R.string.batch_history_interrupted
                BatchRunHistory.Phase.PAUSED -> R.string.batch_pause_title
                BatchRunHistory.Phase.FINISHED -> R.string.batch_history_finished
                BatchRunHistory.Phase.STOPPED -> R.string.batch_history_stopped
                BatchRunHistory.Phase.STALE -> R.string.batch_pause_stale
                BatchRunHistory.Phase.CANCELLED -> R.string.recovery_phase_cancelled
                BatchRunHistory.Phase.FAILED -> R.string.recovery_phase_failed
                null -> R.string.recovery_phase_unknown
            })
        }.toTypedArray()
        lateinit var dialog: AlertDialog
        val builder = AlertDialog.Builder(this)
            .setTitle(getString(R.string.batch_history_title) + "\n" +
                getString(if (review.complete) R.string.batch_history_notice else R.string.move_recovery_partial))
            .setPositiveButton(android.R.string.ok,null)
        if (page.isEmpty()) builder.setMessage(R.string.mutation_recovery_empty)
        else builder.setItems(labels) { _,index ->
            val row = page.getOrNull(index) ?: return@setItems
            consumePrivateDialog(dialog) { showBatchHistoryItems(review,offset,row) }
        }
        if (offset > 0) builder.setNegativeButton(R.string.recovery_protected_previous,null)
        if (offset+page.size < review.rows.size) builder.setNeutralButton(R.string.recovery_protected_next,null)
        dialog = builder.create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
            consumePrivateDialog(dialog) { showBatchHistory(review,offset-32) }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            consumePrivateDialog(dialog) { showBatchHistory(review,offset+32) }
        }
    }

    private fun showBatchHistoryItems(review: BatchRunHistory.Review,offset: Int,row: BatchRunHistory.Row) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val labels = row.items.map { item ->
            item.id.toString() + "\n" + getString(when (item.phase) {
                CopyPhase.PLANNED -> R.string.recovery_phase_planned
                CopyPhase.STAGING -> R.string.recovery_phase_staging
                CopyPhase.VERIFIED -> R.string.recovery_phase_verified
                CopyPhase.PUBLISHING,CopyPhase.UNRESOLVED -> R.string.recovery_review_uncertain
                CopyPhase.COMMITTED -> R.string.move_recovery_committed
                CopyPhase.CANCELLED -> R.string.recovery_phase_cancelled
                CopyPhase.FAILED -> R.string.recovery_phase_failed
                null -> R.string.batch_history_missing_item
            })
        }.toTypedArray()
        val builder = AlertDialog.Builder(this).setTitle(row.id.toString())
            .setPositiveButton(android.R.string.ok,null)
            .setNeutralButton(R.string.recovery_protected_previous,null)
        if (labels.isEmpty()) builder.setMessage(R.string.recovery_phase_unknown)
        else builder.setItems(labels,null)
        if (BatchRunHistory.canForget(row)) builder.setNegativeButton(R.string.batch_history_forget,null)
        val dialog = builder.create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
            consumePrivateDialog(dialog) { confirmForgetBatch(row) }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            consumePrivateDialog(dialog) { showBatchHistory(review,offset) }
        }
    }

    private fun confirmForgetBatch(row: BatchRunHistory.Row) {
        if (!active || loading || pickerOpen || exportSession.busy || !BatchRunHistory.canForget(row)) return
        val dialog = AlertDialog.Builder(this).setTitle(R.string.batch_history_forget)
            .setMessage(getString(R.string.batch_history_forget_warning,row.id.toString()))
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.batch_history_forget,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumePrivateDialog(dialog) { forgetBatchHistory(row) }
        }
    }

    private fun forgetBatchHistory(row: BatchRunHistory.Row) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        recoveryLoading = true
        exportNotice = null
        render()
        try {
            task = worker.submit {
                val removed = try {
                    AppCopyWorkspace.forgetBatch(applicationContext,row) { cancellation.isCanceled }
                    true
                } catch (_: Exception) { false }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token)) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    recoveryLoading = false
                    exportNotice = if (removed) R.string.batch_history_forgotten else R.string.batch_history_forget_uncertain
                    render()
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.batch_history_forget_uncertain
            render()
        }
    }

    private data class HistoricalMutationRow(val id: UUID,val status: Int)
    private data class HistoricalMutationReview(val rows: List<HistoricalMutationRow>,val complete: Boolean,
                                                val publication: Boolean)

    private fun inspectMutationRecovery(publication: Boolean) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        recoveryLoading = true
        exportNotice = null
        render()
        try {
            task = worker.submit {
                val review = try {
                    if (publication) {
                        val observed = AppCopyWorkspace.inspectPublications(applicationContext) {
                            cancellation.isCanceled
                        }
                        HistoricalMutationReview(observed.rows.map { row ->
                            HistoricalMutationRow(row.id,when (row.phase) {
                                ConditionalPublication.Phase.INTENT -> R.string.publication_recovery_intent
                                ConditionalPublication.Phase.PUBLICATION_PENDING,ConditionalPublication.Phase.UNRESOLVED ->
                                    R.string.recovery_review_uncertain
                                ConditionalPublication.Phase.COMMITTED -> R.string.move_recovery_committed
                                ConditionalPublication.Phase.NOT_APPLIED -> R.string.move_recovery_not_applied
                                null -> R.string.recovery_phase_unknown
                            })
                        },observed.complete,true)
                    } else {
                        val observed = AppCopyWorkspace.inspectMoves(applicationContext) { cancellation.isCanceled }
                        HistoricalMutationReview(observed.rows.map { row ->
                            HistoricalMutationRow(row.id,when (row.phase) {
                                ConditionalMove.Phase.INTENT -> R.string.move_recovery_intent
                                ConditionalMove.Phase.REMOVAL_PENDING,ConditionalMove.Phase.UNRESOLVED ->
                                    R.string.recovery_review_uncertain
                                ConditionalMove.Phase.COMMITTED -> R.string.move_recovery_committed
                                ConditionalMove.Phase.NOT_APPLIED -> R.string.move_recovery_not_applied
                                null -> R.string.recovery_phase_unknown
                            })
                        },observed.complete,false)
                    }
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token)) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    recoveryLoading = false
                    exportNotice = if (review == null) R.string.mutation_recovery_unavailable else null
                    render()
                    if (review != null) showMutationRecovery(review)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.mutation_recovery_unavailable
            render()
        }
    }

    private fun showMutationRecovery(review: HistoricalMutationReview,offset: Int = 0) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val page = review.rows.drop(offset).take(64)
        val labels = page.map { row -> row.id.toString() + "\n" + getString(row.status) }.toTypedArray()
        val title = getString(if (review.publication) R.string.publication_recovery_review
            else R.string.move_recovery_review) + "\n" +
            getString(if (review.complete) R.string.mutation_recovery_notice else R.string.move_recovery_partial)
        val builder = AlertDialog.Builder(this).setTitle(title)
            .setPositiveButton(android.R.string.ok,null)
        if (labels.isEmpty()) builder.setMessage(getString(R.string.mutation_recovery_empty))
        else builder.setItems(labels,null)
        if (offset > 0) builder.setNegativeButton(R.string.recovery_protected_previous,null)
        if (offset+page.size < review.rows.size) builder.setNeutralButton(R.string.recovery_protected_next,null)
        val dialog = builder.create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
            consumePrivateDialog(dialog) { showMutationRecovery(review,offset-64) }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            consumePrivateDialog(dialog) { showMutationRecovery(review,offset+64) }
        }
    }

    private fun showProtectedRecoveryJournals(inventory: RecoveryInventory, offset: Int = 0,
        rows: List<com.decopa.filerion.core.ProtectedRecoveryJournal> = inventory.protectedJournals) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val labels = rows.map { row ->
            val phase = when (row.phase) {
                CopyPhase.PLANNED -> R.string.recovery_phase_planned
                CopyPhase.STAGING -> R.string.recovery_phase_staging
                CopyPhase.VERIFIED -> R.string.recovery_phase_verified
                CopyPhase.PUBLISHING,CopyPhase.UNRESOLVED -> R.string.recovery_review_uncertain
                CopyPhase.COMMITTED -> R.string.recovery_committed
                CopyPhase.CANCELLED -> R.string.recovery_phase_cancelled
                CopyPhase.FAILED -> R.string.recovery_phase_failed
                null -> R.string.recovery_phase_unknown
            }
            val payload = when (row.payload) {
                com.decopa.filerion.core.RecoveryPayloadObservation.ABSENT -> R.string.recovery_payload_absent
                com.decopa.filerion.core.RecoveryPayloadObservation.PRESENT_UNVERIFIED -> R.string.recovery_payload_unverified
                com.decopa.filerion.core.RecoveryPayloadObservation.UNKNOWN_OR_INCONSISTENT -> R.string.recovery_payload_unknown
            }
            getString(R.string.recovery_row,row.operationId.toString(),getString(phase),getString(payload))
        }.toTypedArray()
        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.recovery_protected_range,offset+1,offset+labels.size,
                inventory.protectedJournalCount))
            .setItems(labels,null)
            .setPositiveButton(android.R.string.ok,null)
            .apply {
                if (offset > 0) setNegativeButton(R.string.recovery_protected_previous,null)
                if (offset+labels.size < inventory.protectedJournalCount)
                    setNeutralButton(R.string.recovery_protected_next,null)
            }.create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
            consumePrivateDialog(dialog) { loadProtectedRecoveryPage(inventory,
                offset-com.decopa.filerion.core.PROTECTED_JOURNAL_PAGE_SIZE) }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            consumePrivateDialog(dialog) { loadProtectedRecoveryPage(inventory,
                offset+com.decopa.filerion.core.PROTECTED_JOURNAL_PAGE_SIZE) }
        }
    }

    private fun loadProtectedRecoveryPage(inventory: RecoveryInventory, offset: Int) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        recoveryLoading = true
        exportNotice = null
        render()
        try {
            task = worker.submit {
                val rows = try {
                    AppCopyWorkspace.get(applicationContext).protectedJournalPage(inventory,offset) {
                        cancellation.isCanceled
                    }
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token)) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    recoveryLoading = false
                    exportNotice = if (rows == null) R.string.recovery_failed else null
                    render()
                    if (rows != null) showProtectedRecoveryJournals(inventory,offset,rows)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.recovery_failed
            render()
        }
    }

    private fun confirmRecoveryReview(candidate: RecoveryCandidate) {
        if (!active || loading || pickerOpen || exportSession.busy || recoveryCheckSession.busy) return
        val dialog = AlertDialog.Builder(this).setTitle(R.string.recovery_review_title)
            .setMessage(R.string.recovery_review_confirm)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.recovery_review_choose,null)
            .apply {
                if (candidate.checkpoint.mergeSourcesSha256 == null)
                    setNeutralButton(R.string.recovery_independent_save,null)
            }.create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumePrivateDialog(dialog) { launchRecoveryReview(candidate) }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            consumePrivateDialog(dialog) { confirmIndependentRecoveryCopy(candidate) }
        }
    }

    private fun confirmIndependentRecoveryCopy(candidate: RecoveryCandidate) {
        if (!active || loading || pickerOpen || exportSession.busy || recoveryCheckSession.busy ||
            candidate.checkpoint.mergeSourcesSha256 != null) return
        val dialog = AlertDialog.Builder(this).setTitle(R.string.recovery_independent_save)
            .setMessage(R.string.recovery_independent_confirm)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.recovery_independent_save,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumePrivateDialog(dialog) { prepareRecoveryExport(candidate,independent=true) }
        }
    }

    @Suppress("DEPRECATION")
    private fun launchRecoveryReview(candidate: RecoveryCandidate) {
        if (!active || loading || pickerOpen || exportSession.busy || !recoveryCheckSession.begin(candidate)) return
        val code = pickerRequestCodes.allocate()
        if (code == null) {
            recoveryCheckSession.clear()
            exportNotice = R.string.recovery_review_failed
            render()
            return
        }
        pickerOpen = true
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "*/*"
                addCategory(Intent.CATEGORY_OPENABLE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },code)
        } catch (_: RuntimeException) {
            pickerRequestCodes.clear()
            recoveryCheckSession.clear()
            pickerOpen = false
            exportNotice = R.string.recovery_review_failed
        }
        render()
    }

    private fun performRecoveryReview(candidate: RecoveryCandidate,selection: Intent) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        recoveryLoading = true
        exportNotice = null
        render()
        try {
            task = worker.submit {
                val reader = com.decopa.filerion.storage.SafRecoveryTargetReader(applicationContext)
                var uri: Uri? = null
                var denied = false
                val matched = try {
                    val target = reader.resolve(selection)
                    uri = target
                    reader.review(AppCopyWorkspace.get(applicationContext),candidate,target,cancellation)
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token)) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    recoveryLoading = false
                    exportNotice = when {
                        denied || uri?.let { !reader.granted(it) } == true -> R.string.access_denied
                        cancellation.isCanceled || matched == null -> R.string.recovery_review_failed
                        matched -> R.string.recovery_review_match
                        else -> R.string.recovery_review_different
                    }
                    if (tree != null && result == null) load() else render()
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.recovery_review_failed
            render()
        }
    }

    private fun showRecoveryActions(candidate: RecoveryCandidate) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val checkpoint = candidate.checkpoint
        if (checkpoint.mergeSourcesSha256 != null ||
            checkpoint.progress.phase !in setOf(CopyPhase.VERIFIED,CopyPhase.COMMITTED,CopyPhase.CANCELLED)) {
            confirmRecoveryDiscard(candidate)
            return
        }
        val retained = checkpoint.progress.phase != CopyPhase.VERIFIED
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.recovery_title)
            .setMessage(getString(if (retained) R.string.recovery_retained_save_warning
                else R.string.recovery_save_warning,checkpoint.id.toString()))
            .setPositiveButton(R.string.recovery_save,null)
            .setNeutralButton(R.string.recovery_remove,null)
            .setNegativeButton(android.R.string.cancel,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumePrivateDialog(dialog) { prepareRecoveryExport(candidate,retained=retained) }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            consumePrivateDialog(dialog) { confirmRecoveryDiscard(candidate) }
        }
    }

    private fun showNewTextTemplate() {
        if (!active || loading || pickerOpen || exportSession.busy) return
        propertiesDialog?.dismiss()
        val choices = TextTemplate.entries
        val labels = choices.map { template ->
            getString(when (template) {
                TextTemplate.EMPTY -> R.string.template_empty
                TextTemplate.MARKDOWN -> R.string.template_markdown
                TextTemplate.JSON -> R.string.template_json
            })
        }
        var selected = choices.first()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
        }
        content.addView(TextView(this).apply { setText(R.string.template_notice) })
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_item,labels).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            contentDescription = getString(R.string.template_type)
        }
        val details = TextView(this).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        val preview = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        fun showSelected() {
            details.text = getString(R.string.template_details,selected.suggestedName,selected.mime,selected.bytes)
            preview.text = selected.content.ifEmpty { getString(R.string.template_empty_content) }
        }
        showSelected()
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                selected = choices.getOrNull(position) ?: return
                showSelected()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        content.addView(spinner)
        content.addView(details)
        content.addView(preview)
        val dialog = AlertDialog.Builder(this).setTitle(R.string.template_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.template_choose_target,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (!active || loading || pickerOpen || exportSession.busy ||
                propertiesDialog !== dialog || !dialog.isShowing) return@setOnClickListener
            // Use the current, displayed spinner choice; no typed path or source identity.
            if (choices.getOrNull(spinner.selectedItemPosition) !== selected) return@setOnClickListener
            dialog.dismiss()
            prepareTemplateExport(selected)
        }
    }

    private fun prepareTemplateExport(template: TextTemplate) =
        preparePrivateTextExport(template.suggestedName,template.mime,template.bytes,
            TextDraftPolicy.MAX_BYTES.toLong(),open=template::open)

    private fun preparePrivateTextExport(name: String, mime: String, bytes: Long,
                                         maxBytes: Long, source: ExportSourceScope<Uri>? = null,
                                         open: () -> java.io.InputStream) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportLoading = true
        exportNotice = null
        render()
        try {
            task = worker.submit {
                val prepared = try {
                    val stager = AppCopyWorkspace.get(applicationContext)
                    val receipt = stager.stage(UUID.randomUUID(),open,maxBytes,bytes) { cancellation.isCanceled }
                    cancellation.throwIfCanceled()
                    val request = SafNewDocumentExporter(applicationContext,stager).createIntent(name,mime)
                    PendingExport(receipt,source?.root?.authority,source?.singleId,mime,
                        sourceScope=source) to request
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token)) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportLoading = false
                    if (prepared == null) {
                        exportNotice = R.string.export_failed
                        render()
                    } else launchExportPicker(prepared.first,prepared.second)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.export_failed
            render()
        }
    }

    private fun prepareRecoveryExport(candidate: RecoveryCandidate,independent: Boolean = false,
                                      retained: Boolean = false) {
        if (!active || loading || pickerOpen || exportSession.busy || recoveryCheckSession.busy ||
            candidate.checkpoint.mergeSourcesSha256 != null || (independent && retained) ||
            (when {
                independent -> candidate.checkpoint.progress.phase !in setOf(CopyPhase.PUBLISHING,CopyPhase.UNRESOLVED)
                retained -> candidate.checkpoint.progress.phase !in setOf(CopyPhase.COMMITTED,CopyPhase.CANCELLED)
                else -> candidate.checkpoint.progress.phase != CopyPhase.VERIFIED
            })) return
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportLoading = true
        exportNotice = null
        render()
        try {
            task = worker.submit {
                val prepared = try {
                    val stager = AppCopyWorkspace.get(applicationContext)
                    val checkpoint = candidate.checkpoint
                    if (stager.checkpoint(checkpoint.id) != checkpoint)
                        throw java.io.IOException("Recovery selection changed")
                    val cloned = when {
                        independent -> stager.cloneInterruptedExport(candidate,UUID.randomUUID()) {
                            cancellation.isCanceled
                        }
                        retained -> stager.cloneRetainedRecovery(candidate,UUID.randomUUID()) {
                            cancellation.isCanceled
                        }
                        else -> null
                    }
                    val receipt = cloned?.first ?: stager.revalidate(checkpoint.id) { cancellation.isCanceled }
                    if (receipt.evidence != checkpoint.evidence ||
                        receipt.evidence.bytes > ExportPolicy.MAX_BYTES)
                        throw java.io.IOException("Recovery receipt rejected")
                    cancellation.throwIfCanceled()
                    // Peer transfer carries no trusted filename or MIME. Choose a
                    // new generic document; the user may rename it in the picker.
                    val mime = "application/octet-stream"
                    val request = SafNewDocumentExporter(applicationContext,stager)
                        .createIntent("recovered-"+receipt.operationId+".bin",mime)
                    PendingExport(receipt,null,null,mime,recoveryExclusion=cloned?.second) to request
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token)) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportLoading = false
                    if (prepared == null) {
                        exportNotice = R.string.export_failed
                        render()
                    } else launchExportPicker(prepared.first,prepared.second)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.export_failed
            render()
        }
    }

    private fun confirmRecoveryDiscard(candidate: RecoveryCandidate) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.recovery_remove)
            .setMessage(getString(R.string.recovery_warning, candidate.checkpoint.id.toString()))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.recovery_remove,null)
            .create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumePrivateDialog(dialog) { manageRecovery(candidate) }
        }
    }

    private fun formatKnownBytes(value: java.math.BigInteger): String =
        if (value.bitLength() <= 63)
            android.text.format.Formatter.formatFileSize(this, value.toLong())
        else getString(R.string.storage_exact_bytes, value.toString())

    private fun showAutomationPreview(snapshot: DirectoryResult.Entries) {
        val tab = tabs.active ?: return
        val identity = renderIdentity
        fun current() = !previewLoading && !scanLoading && !externalLoading && !recoveryLoading &&
            !exportLoading && renderIdentity === identity && allowScopedSnapshot(tab,snapshot)
        if (!current()) return
        propertiesDialog?.dismiss()
        val labels = arrayOf(getString(R.string.automation_empty),getString(R.string.automation_medium))
        val rules = listOf(AutomationPreview.Rule(1,0,0),
            AutomationPreview.Rule(1,1024L*1024,ExportPolicy.MAX_BYTES))
        lateinit var chooser: AlertDialog
        chooser = AlertDialog.Builder(this).setTitle(R.string.automation_title)
            .setItems(labels) { _, which ->
                if (propertiesDialog !== chooser || !chooser.isShowing ||
                    !current() || which !in rules.indices) return@setItems
                val review = AutomationPreview.evaluate(rules[which],snapshot)
                val body = when (review) {
                    is AutomationPreview.Result.Blocked -> getString(when (review.reason) {
                        AutomationPreview.Block.INCOMPLETE -> R.string.automation_incomplete
                        AutomationPreview.Block.INVALID_LISTING -> R.string.automation_invalid
                        AutomationPreview.Block.QUOTA -> R.string.automation_quota
                    })
                    is AutomationPreview.Result.Review -> buildString {
                        append(getString(R.string.automation_summary,review.matches.size,
                            android.text.format.Formatter.formatFileSize(this@MainActivity,review.totalBytes),
                            review.uncertain))
                        for (match in review.matches) {
                            append("\n")
                            append(getString(R.string.automation_row,match.label,
                                android.text.format.Formatter.formatFileSize(this@MainActivity,match.bytes)))
                        }
                    }
                }
                if (propertiesDialog !== chooser || !chooser.isShowing || !current()) return@setItems
                val dialog = AlertDialog.Builder(this).setTitle(labels[which])
                    .setMessage(getString(R.string.automation_notice)+"\n\n"+body)
                    .setPositiveButton(android.R.string.ok,null).create()
                propertiesDialog = dialog
                dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
                dialog.show()
            }.setNegativeButton(android.R.string.cancel,null).create()
        propertiesDialog = chooser
        chooser.setOnDismissListener { if (propertiesDialog === chooser) propertiesDialog = null }
        chooser.show()
    }

    private fun showNameSimilarity(snapshot: DirectoryResult.Entries, threshold: Int) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot)) return
        val identity = renderIdentity
        val report = NameSimilarity.review(snapshot,threshold)
        val text = buildString {
            append(getString(R.string.similarity_notice,threshold))
            if (report == null) {
                append("\n\n").append(getString(R.string.similarity_unavailable))
            } else {
                append("\n\n").append(getString(R.string.similarity_counts,
                    report.considered,report.excluded,report.matchingPairs,report.hints.size))
                if (!report.complete) append("\n").append(getString(R.string.duplicate_partial))
                if (report.hints.isEmpty()) append("\n\n").append(getString(R.string.similarity_none))
                for (hint in report.hints) {
                    append("\n\n").append(getString(R.string.similarity_pair,hint.percent,
                        DisplayLabel.safe(hint.first.displayName),DisplayLabel.safe(hint.second.displayName)))
                }
            }
        }
        propertiesDialog?.dismiss()
        val next = if (threshold == 80) 60 else 80
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.similarity_title)
            .setMessage(text)
            .setNeutralButton(getString(R.string.similarity_threshold,next),null)
            .setPositiveButton(android.R.string.ok,null)
            .create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            if (renderIdentity !== identity) return@setOnClickListener
            consumeScopedDialog(dialog,tab,snapshot) { showNameSimilarity(snapshot,next) }
        }
    }

    private fun showStorageAnalysis(snapshot: DirectoryResult.Entries) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot)) return
        val identity = renderIdentity
        val report = StorageAnalysis.analyze(snapshot) ?: return
        lateinit var dialog: AlertDialog
        fun current() = propertiesDialog === dialog && dialog.isShowing &&
            renderIdentity === identity && allowScopedSnapshot(tab,snapshot)
        fun size(value: java.math.BigInteger): String = formatKnownBytes(value)
        val notice = getString(R.string.storage_notice, report.loaded, report.files, report.folders,
            report.unknownKind, report.unknownSizes, report.emptyFiles, size(report.knownBytes)) +
            if (report.complete) "" else "\n" + getString(R.string.duplicate_partial)
        val categories = ArrayList<Pair<StorageKind, String>>()
        for (bucket in report.buckets) {
            val label = when (bucket.kind) {
                StorageKind.IMAGE -> R.string.storage_image
                StorageKind.VIDEO -> R.string.storage_video
                StorageKind.AUDIO -> R.string.storage_audio
                StorageKind.ARCHIVE -> R.string.storage_archive
                StorageKind.DOCUMENT -> R.string.storage_document
                StorageKind.APPLICATION -> R.string.storage_application
                StorageKind.OTHER -> R.string.storage_other
            }
            categories.add(bucket.kind to getString(R.string.storage_bucket, getString(label),
                bucket.files, size(bucket.knownBytes), bucket.unknownSizes))
        }
        propertiesDialog?.dismiss()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            addView(TextView(this@MainActivity).apply { text = notice })
            addView(Button(this@MainActivity).apply {
                setText(R.string.subtree_title)
                isAllCaps = false
                setOnClickListener {
                    if (!current()) return@setOnClickListener
                    dialog.dismiss()
                    confirmSubtreeAnalysis(snapshot)
                }
            })
            addView(Button(this@MainActivity).apply {
                setText(R.string.similarity_title)
                isAllCaps = false
                setOnClickListener {
                    if (!current()) return@setOnClickListener
                    dialog.dismiss()
                    showNameSimilarity(snapshot,80)
                }
            })
            if (categories.isNotEmpty()) {
                addView(TextView(this@MainActivity).apply {
                    setText(R.string.storage_filter_hint)
                    setPadding(0, dp(8), 0, dp(4))
                })
                for ((kind,label) in categories) addView(Button(this@MainActivity).apply {
                    text = getString(R.string.storage_show_category,label)
                    isAllCaps = false
                    setOnClickListener {
                        if (!current()) return@setOnClickListener
                        selection.end()
                        tabs.showCategory(kind)
                        dialog.dismiss()
                        render()
                    }
                })
            }
            if (report.largest.isNotEmpty()) {
                addView(TextView(this@MainActivity).apply {
                    setText(R.string.storage_largest)
                    setPadding(0, dp(8), 0, dp(4))
                })
                for (entry in report.largest) {
                    val raw = DisplayLabel.safe(entry.displayName)
                    val cut = if (raw.length > 240 && Character.isHighSurrogate(raw[239])) 239 else 240
                    val name = if (raw.length > 240) raw.take(cut) + "…" else raw
                    addView(Button(this@MainActivity).apply {
                        text = getString(R.string.storage_open_properties,
                            getString(R.string.storage_largest_row,name,
                                size(java.math.BigInteger.valueOf(requireNotNull(entry.sizeBytes)))))
                        isAllCaps = false
                        setOnClickListener {
                            if (!current()) return@setOnClickListener
                            // Properties still requires the exact original row and
                            // applies its existing preview/export admission gates.
                            dialog.dismiss()
                            showProperties(entry,snapshot)
                        }
                    })
                }
            }
        }
        dialog = AlertDialog.Builder(this)
            .setTitle(R.string.storage_analysis)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(android.R.string.ok, null)
            .create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    /** Search observations never confer authority to open a document. */
    private fun searchHitGrantsPresent(root: Uri, hit: SubtreeSearch.Hit): Boolean {
        if (!previewGrantsPresent(root,hit.parent.currentId,hit.entry)) return false
        for (index in 0 until hit.parent.depth) {
            val frame = hit.parent.frameAt(index) ?: return false
            if (!previewGrantsPresent(root,hit.parent.frameAt(index-1)?.documentId,frame)) return false
        }
        return true
    }

    private fun promptSubtreeSearch(tab: ExplorerTab<Uri>, snapshot: DirectoryResult.Entries) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        val query = EditText(this).apply {
            hint = getString(R.string.tree_search_hint)
            contentDescription = getString(R.string.tree_search_hint)
            isSaveEnabled = false
            setSingleLine(true)
            filters = arrayOf(InputFilter.LengthFilter(EntryView.MAX_QUERY_CHARS+1))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16),dp(8),dp(16),dp(8))
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.tree_search_notice,SubtreeAnalysis.MAX_FOLDERS,
                    DirectoryListing.MAX_ENTRIES,SubtreeAnalysis.MAX_DEPTH,SubtreeSearch.MAX_HITS)
            })
            addView(query)
        }
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.tree_search_title)
            .setView(content).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.search_go,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            val value = query.text.toString()
            if (value.isBlank() || value.length > EntryView.MAX_QUERY_CHARS) {
                query.error = getString(R.string.tree_search_invalid)
                return@setOnClickListener
            }
            consumeScopedDialog(dialog,tab,snapshot) { runSubtreeSearch(tab,snapshot,value) }
        }
    }

    private fun runSubtreeSearch(tab: ExplorerTab<Uri>, snapshot: DirectoryResult.Entries, query: String) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        selection.end()
        passiveResult = null
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        message = null
        render()
        try {
            task = worker.submit {
                var failure = R.string.tree_search_failed
                val report = try {
                    val reader = SafRootReader(applicationContext)
                    val started = SystemClock.elapsedRealtime()
                    val observed = SubtreeSearch.scan(tab.trail,query,
                        { cancellation.isCanceled },
                        { SystemClock.elapsedRealtime()-started >= SubtreeAnalysis.MAX_MILLIS },
                        { hit -> searchHitGrantsPresent(tab.root,hit) },
                        { folder -> reader.list(tab.root,cancellation,folder.currentId,folder.parentId) })
                    cancellation.throwIfCanceled()
                    if (!isGrantedTree(tab.root)) throw SecurityException("Search scope denied")
                    observed
                } catch (_: java.io.InterruptedIOException) {
                    failure = R.string.query_cancelled
                    null
                } catch (_: android.os.OperationCanceledException) {
                    failure = R.string.query_cancelled
                    null
                } catch (_: SecurityException) {
                    failure = R.string.access_denied
                    null
                } catch (_: java.io.IOException) { null }
                catch (_: RuntimeException) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab ||
                        result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    if (!isGrantedTree(tab.root) || failure == R.string.access_denied ||
                        report?.hits?.any { !searchHitGrantsPresent(tab.root,it) } == true) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        render()
                        return@runOnUiThread
                    }
                    message = if (report == null) failure else null
                    render()
                    if (report != null) showSubtreeSearchResults(tab,snapshot,query,report)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            message = R.string.tree_search_failed
            render()
        }
    }

    private fun showSubtreeSearchResults(tab: ExplorerTab<Uri>, snapshot: DirectoryResult.Entries,
                                         query: String, report: SubtreeSearch.Report) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        fun shortLabel(value: String, limit: Int): String {
            val safe = DisplayLabel.safe(value)
            if (safe.length <= limit) return safe
            val cut = if (Character.isHighSurrogate(safe[limit-1])) limit-1 else limit
            return safe.take(cut)+"…"
        }
        val rows = report.hits.map { hit ->
            val labels = hit.parent.labels()
            val location = if (labels.isEmpty()) getString(R.string.selected_root)
                else (if (labels.size > 4) "… / " else "") +
                    labels.takeLast(4).joinToString(" / ") { shortLabel(it,60) }
            shortLabel(hit.entry.displayName,180)+"\n"+location
        }
        val notice = getString(R.string.tree_search_summary,report.hits.size,report.queriedFolders,
            report.observedRows)+"\n"+getString(if (report.complete) R.string.tree_search_observed
                else R.string.tree_search_partial)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
            addView(TextView(this@MainActivity).apply {
                text = notice
                isSaveEnabled = false
            })
        }
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.tree_search_title)
            .setView(content).setNegativeButton(android.R.string.cancel,null).create()
        if (rows.isNotEmpty()) content.addView(ListView(this).apply {
            isSaveEnabled = false
            adapter = ArrayAdapter(this@MainActivity,android.R.layout.simple_list_item_1,rows)
            setOnItemClickListener { _,_,index,_ ->
                val hit = report.hits.getOrNull(index) ?: return@setOnItemClickListener
                consumeScopedDialog(dialog,tab,snapshot) {
                    if (!searchHitGrantsPresent(tab.root,hit)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        render()
                    } else {
                        // Open the observed containing location, never the stale
                        // hit itself. The normal scoped listing must run again.
                        cancelQuery()
                        tabs.navigate(hit.parent)
                        tabs.setFilter(query)
                        result = null
                        load()
                    }
                }
            }
        },LinearLayout.LayoutParams(-1,dp(280)))
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun promptFolderTextSearch(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        val input = EditText(this).apply {
            hint = getString(R.string.preview_find_input)
            contentDescription = hint
            isSingleLine = true
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters = arrayOf(InputFilter { _,start,end,dest,dstart,dend ->
                EntryView.overflowReplacement(dest.length-(dend-dstart),end-start)
            })
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16),dp(8),dp(16),dp(8))
            addView(TextView(this@MainActivity).apply { setText(R.string.folder_text_search_notice) })
            addView(input)
        }
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.folder_text_search)
            .setView(content).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.search_go,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener {
            input.text?.clear()
            if (propertiesDialog === dialog) propertiesDialog = null
        }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            val query = input.text.toString()
            if (!FolderTextSearch.validQuery(query)) {
                input.error = getString(R.string.preview_find_invalid)
                return@setOnClickListener
            }
            consumeScopedDialog(dialog,tab,snapshot) { runFolderTextSearch(tab,snapshot,query) }
        }
    }

    private fun runFolderTextSearch(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,query: String) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        selection.end()
        passiveResult = null
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        message = null
        render()
        try {
            task = worker.submit {
                var failure = R.string.folder_text_search_failed
                val report = try {
                    val reader = SafScopedReader(applicationContext)
                    val started = SystemClock.elapsedRealtime()
                    val observed = FolderTextSearch.scan(snapshot,query,
                        { cancellation.isCanceled },
                        { SystemClock.elapsedRealtime()-started >= FolderTextSearch.MAX_MILLIS }) { entry ->
                        reader.read(tab.root,tab.trail.currentId,entry,snapshot,cancellation) { open,stopped,size ->
                            PlainTextPreview.readObserved(open,size,stopped)
                        }
                    }
                    cancellation.throwIfCanceled()
                    observed
                } catch (_: java.io.InterruptedIOException) {
                    failure = R.string.query_cancelled
                    null
                } catch (_: android.os.OperationCanceledException) {
                    failure = R.string.query_cancelled
                    null
                } catch (_: SecurityException) {
                    failure = R.string.access_denied
                    null
                } catch (_: java.io.IOException) { null }
                catch (_: RuntimeException) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || result !== snapshot)
                        return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    if (!isGrantedTree(tab.root) || failure == R.string.access_denied ||
                        report?.checked?.any { !previewGrantsPresent(tab.root,tab.trail.currentId,it) } == true) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        render()
                        return@runOnUiThread
                    }
                    message = if (report == null) failure else null
                    render()
                    if (report != null) showFolderTextSearch(tab,snapshot,report)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            message = R.string.folder_text_search_failed
            render()
        }
    }

    private fun showFolderTextSearch(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,
                                     report: FolderTextSearch.Report) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.folder_text_search_summary,report.hits.size,
                    report.checked.size,report.eligible,report.failed,report.prefixes) + "\n" +
                    getString(if (report.complete) R.string.folder_text_search_complete else R.string.folder_text_search_partial)
                isSaveEnabled = false
            })
        }
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.folder_text_search)
            .setView(content).setPositiveButton(android.R.string.ok,null).create()
        if (report.hits.isNotEmpty()) {
            val rows = report.hits.map { hit ->
                val safe = DisplayLabel.safe(hit.entry.displayName)
                val label = if (safe.length <= 240) safe else safe.take(
                    if (safe[239].isHighSurrogate()) 239 else 240)+"…"
                label+"\n"+getString(if (hit.prefixOnly) R.string.folder_text_search_hit_prefix
                    else R.string.folder_text_search_hit,hit.count)
            }
            content.addView(ListView(this).apply {
                isSaveEnabled = false
                adapter = ArrayAdapter(this@MainActivity,android.R.layout.simple_list_item_1,rows)
                setOnItemClickListener { _,_,index,_ ->
                    val hit = report.hits.getOrNull(index) ?: return@setOnItemClickListener
                    if (propertiesDialog !== dialog || !dialog.isShowing ||
                        !allowScopedEntry(tab,snapshot,hit.entry)) return@setOnItemClickListener
                    dialog.dismiss()
                    showProperties(hit.entry,snapshot)
                }
            },LinearLayout.LayoutParams(-1,dp(280)))
        }
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun scanFolderCopyPlan(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,
                                   entry: DirectoryEntry) {
        if (!allowScopedEntry(tab,snapshot,entry) || !entry.isDirectory || !snapshot.complete) return
        val root = tab.root
        val parent = tab.trail
        val session = storageSession.capture()
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        scanLoading = true
        message = null
        render()
        try {
            task = worker.submit {
                var denied = false
                val plan = try {
                    val reader = SafRootReader(applicationContext)
                    val started = SystemClock.elapsedRealtime()
                    FolderCopyPlan.build(parent,snapshot,entry,
                        { cancellation.isCanceled || !storageSession.current(session) },
                        { SystemClock.elapsedRealtime()-started >= SubtreeAnalysis.MAX_MILLIS }) { folder ->
                        reader.list(root,cancellation,folder.currentId,folder.parentId)
                    }
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab ||
                        trail !== parent || tree != root || result !== snapshot) return@runOnUiThread
                    loading = false
                    scanLoading = false
                    signal = null
                    task = null
                    if (denied || !storageSession.current(session) ||
                        !previewGrantsPresent(root,parent.currentId,entry)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        render()
                    } else {
                        message = if (plan == null) R.string.folder_copy_blocked else null
                        render()
                        if (plan != null) showFolderCopyPlan(tab,snapshot,plan)
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            message = R.string.folder_copy_blocked
            render()
        }
    }

    private fun folderCopyGrantsPresent(root: Uri,plan: FolderCopyPlan): Boolean {
        // Deduplicate the retained opaque ancestor observations; no provider
        // topology query or physical identity claim on the UI thread.
        val checked = HashSet<Pair<String?,String>>()
        fun granted(parent: String?,entry: DirectoryEntry): Boolean =
            !checked.add(parent to entry.documentId) || previewGrantsPresent(root,parent,entry)
        for (folder in plan.folders) for (index in 0 until folder.depth) {
            val frame = folder.frameAt(index) ?: return false
            if (!granted(folder.frameAt(index-1)?.documentId,frame)) return false
        }
        return plan.files.all { granted(it.parent.currentId,it.entry) }
    }

    private fun showFolderCopyPlan(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,plan: FolderCopyPlan) {
        if (!allowScopedEntry(tab,snapshot,plan.selected)) return
        if (!folderCopyGrantsPresent(tab.root,plan)) {
            clearDeniedListing()
            message = R.string.access_denied
            render()
            return
        }
        fun label(parent: FolderTrail,name: String): String =
            (parent.labels().drop(plan.start.depth-1)+name).joinToString(" / ") {
                DisplayLabel.safe(it).take(180)
            }
        val fileLabels = plan.files.map { label(it.parent,it.entry.displayName) +
            " · " + android.text.format.Formatter.formatFileSize(this,requireNotNull(it.entry.sizeBytes)) }
        val folderLabels = plan.folders.map {
            it.labels().drop(plan.start.depth-1).joinToString(" / ") { name -> DisplayLabel.safe(name).take(180) } + " /"
        }
        val rows = fileLabels + folderLabels
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.folder_copy_summary,plan.folders.size,plan.files.size,
                    android.text.format.Formatter.formatFileSize(this@MainActivity,plan.bytes)) +
                    "\n\n" + getString(R.string.folder_copy_notice)
                isSaveEnabled = false
            })
        }
        lateinit var dialog: AlertDialog
        content.addView(ListView(this).apply {
            isSaveEnabled = false
            adapter = ArrayAdapter(this@MainActivity,android.R.layout.simple_list_item_1,rows)
            setOnItemClickListener { _,_,index,_ ->
                val item = plan.files.getOrNull(index) ?: return@setOnItemClickListener
                consumeScopedDialog(dialog,tab,snapshot) {
                    confirmFolderCopyFile(tab,snapshot,plan,item)
                }
            }
        },LinearLayout.LayoutParams(-1,dp(280)))
        propertiesDialog?.dismiss()
        dialog = AlertDialog.Builder(this).setTitle(R.string.folder_copy_plan).setView(content)
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun confirmFolderCopyFile(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,
                                      plan: FolderCopyPlan,item: FolderCopyPlan.File) {
        if (!allowScopedEntry(tab,snapshot,plan.selected) || plan.files.none { it === item } ||
            !searchHitGrantsPresent(tab.root,SubtreeSearch.Hit(item.parent,item.entry))) return
        val dialog = AlertDialog.Builder(this).setTitle(R.string.copy_selected)
            .setMessage(getString(R.string.folder_copy_file_confirm,DisplayLabel.safe(item.entry.displayName).take(180)))
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.copy_selected,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) { prepareFolderCopyFile(tab,snapshot,plan,item) }
        }
    }

    private fun prepareFolderCopyFile(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,
                                      plan: FolderCopyPlan,item: FolderCopyPlan.File) {
        if (!allowScopedEntry(tab,snapshot,plan.selected) || plan.files.none { it === item } ||
            !searchHitGrantsPresent(tab.root,SubtreeSearch.Hit(item.parent,item.entry))) return
        val root = tab.root
        val trailAtStart = tab.trail
        val session = storageSession.capture()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportLoading = true
        exportNotice = null
        render()
        val observer = transferObserver(token)
        try {
            task = worker.submit {
                var denied = false
                val prepared = try {
                    val current = SafRootReader(applicationContext).list(root,cancellation,
                        item.parent.currentId,item.parent.parentId)
                    if (current == DirectoryResult.Failure(ListingFailure.DENIED))
                        throw SecurityException("Folder source denied")
                    val fresh = current as? DirectoryResult.Entries ?: throw java.io.IOException("Folder unavailable")
                    val entry = item.reobserve(fresh) ?: throw java.io.IOException("Folder source changed")
                    if (!storageSession.current(session)) throw StagedCopy.Cancelled()
                    val stager = AppCopyWorkspace.get(applicationContext)
                    val receipt = SafCopyImporter(applicationContext,stager).stage(root,item.parent.currentId,
                        entry,fresh,UUID.randomUUID(),requireNotNull(entry.sizeBytes),cancellation,observer)
                    cancellation.throwIfCanceled()
                    val authority = requireNotNull(root.authority)
                    val mime = requireNotNull(entry.mimeType)
                    val exclusions = java.util.Collections.unmodifiableSet(plan.files.map {
                        MergeSourceExclusion.fingerprint(DocumentsContract.buildDocumentUri(
                            authority,it.entry.documentId).toString())
                    }.toSet())
                    PendingExport(receipt,authority,entry.documentId,mime,
                        sourceScope=ExportSourceScope.capture(root,item.parent.currentId,listOf(entry),fresh),
                        folderExclusions=exclusions) to SafNewDocumentExporter(applicationContext,stager)
                            .createIntent(entry.displayName,mime)
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || tree != root ||
                        trail !== trailAtStart || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportLoading = false
                    if (denied || !storageSession.current(session) ||
                        !searchHitGrantsPresent(root,SubtreeSearch.Hit(item.parent,item.entry))) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        exportNotice = R.string.export_interrupted
                        render()
                    } else if (prepared == null) {
                        exportNotice = R.string.folder_copy_blocked
                        render()
                    } else launchExportPicker(prepared.first,prepared.second)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.export_failed
            render()
        }
    }

    private fun confirmSubtreeAnalysis(snapshot: DirectoryResult.Entries) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot)) return
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.subtree_title)
            .setMessage(getString(R.string.subtree_notice,SubtreeAnalysis.MAX_FOLDERS,
                DirectoryListing.MAX_ENTRIES,SubtreeAnalysis.MAX_DEPTH,SubtreeAnalysis.MAX_MILLIS/1000))
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.duplicate_start,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) { scanSubtree(snapshot) }
        }
    }

    private fun scanSubtree(snapshot: DirectoryResult.Entries) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot)) return
        val selected = tab.root
        val selectedTrail = tab.trail
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        scanLoading = true
        message = null
        render()
        try {
            task = worker.submit {
                var failure = R.string.duplicate_unavailable
                val report = try {
                    cancellation.throwIfCanceled()
                    if (!isGrantedTree(selected)) throw SecurityException("Scope denied")
                    val reader = SafRootReader(applicationContext)
                    val start = SystemClock.elapsedRealtime()
                    val scanned = SubtreeAnalysis.scan(selectedTrail,{ cancellation.isCanceled },
                        { SystemClock.elapsedRealtime()-start >= SubtreeAnalysis.MAX_MILLIS }) { folder ->
                        reader.list(selected,cancellation,folder.currentId,folder.parentId)
                    }
                    cancellation.throwIfCanceled()
                    if (!isGrantedTree(selected)) throw SecurityException("Scope denied")
                    scanned
                } catch (_: java.io.InterruptedIOException) {
                    failure = R.string.query_cancelled
                    null
                } catch (_: android.os.OperationCanceledException) {
                    failure = R.string.query_cancelled
                    null
                } catch (_: SecurityException) {
                    failure = R.string.access_denied
                    null
                } catch (_: java.io.IOException) {
                    null
                } catch (_: RuntimeException) {
                    null
                }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab ||
                        tree != selected || trail !== selectedTrail || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    scanLoading = false
                    // A worker's final scope check cannot authorize a later UI callback.
                    if (!isGrantedTree(selected) || (report == null && failure == R.string.access_denied)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        render()
                        return@runOnUiThread
                    }
                    message = if (report == null) failure else null
                    render()
                    if (report != null) showSubtreeReport(report,tab,snapshot)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            message = R.string.duplicate_unavailable
            render()
        }
    }

    private fun showSubtreeReport(report: SubtreeAnalysis.Report, tab: ExplorerTab<Uri>,
                                  snapshot: DirectoryResult.Entries) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        val storage = report.storage
        val description = getString(R.string.subtree_result,report.queriedFolders,storage.loaded,
            storage.files,storage.folders,storage.unknownKind,storage.unknownSizes,
            formatKnownBytes(storage.knownBytes)) + "\n\n" +
            getString(if (storage.complete) R.string.subtree_observed else R.string.subtree_partial)
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.subtree_title)
            .setMessage(description).setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun confirmDuplicateScan(snapshot: DirectoryResult.Entries) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot)) return
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.duplicate_scan)
            .setMessage(getString(R.string.duplicate_confirm))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.duplicate_start,null)
            .create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) { scanDuplicates(snapshot) }
        }
    }

    private fun scanDuplicates(snapshot: DirectoryResult.Entries) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot)) return
        val selected = tab.root
        val selectedTrail = tab.trail
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        scanLoading = true
        message = null
        render()
        try {
            task = worker.submit {
                var failure = R.string.duplicate_unavailable
                val report = try {
                    cancellation.throwIfCanceled()
                    if (!isGrantedTree(selected)) throw SecurityException("Scope denied")
                    SafDuplicateScanner(applicationContext).scan(selected, selectedTrail.currentId, snapshot, cancellation)
                } catch (_: java.io.InterruptedIOException) {
                    failure = R.string.query_cancelled
                    null
                } catch (_: android.os.OperationCanceledException) {
                    failure = R.string.query_cancelled
                    null
                } catch (_: SecurityException) {
                    failure = R.string.access_denied
                    null
                } catch (_: java.io.IOException) {
                    null
                } catch (_: RuntimeException) {
                    null
                }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab ||
                        tree != selected || trail !== selectedTrail || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    scanLoading = false
                    // A worker's final scope check cannot authorize a later UI callback.
                    if (!isGrantedTree(selected) || (report == null && failure == R.string.access_denied)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        render()
                        return@runOnUiThread
                    }
                    message = if (report == null) failure else null
                    render()
                    if (report != null) showDuplicateReport(report,tab,snapshot)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            message = R.string.duplicate_unavailable
            render()
        }
    }

    private fun showDuplicateReport(report: DuplicateReport, tab: ExplorerTab<Uri>,
                                    snapshot: DirectoryResult.Entries) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        val logical = report.logicalSummary()
        val notice = getString(R.string.duplicate_notice, report.loaded, report.hashed,
            report.uniqueSize, report.excluded, report.budgetSkipped, report.failed) +
            "\n\n" + getString(R.string.duplicate_logical_summary,report.groups.size,logical.matchedRows,
                android.text.format.Formatter.formatFileSize(this,logical.matchedBytes),
                android.text.format.Formatter.formatFileSize(this,logical.additionalBytes)) +
            (if (report.listingComplete) "" else "\n" + getString(R.string.duplicate_partial))
        val rows = report.groups.flatMapIndexed { index, group ->
            listOf(getString(R.string.duplicate_group, index + 1, group.entries.size,
                android.text.format.Formatter.formatFileSize(this, group.bytes))) +
                group.entries.map { entry ->
                    val raw = DisplayLabel.safe(entry.displayName)
                    val cut = if (raw.length > 240 && Character.isHighSurrogate(raw[239])) 239 else 240
                    if (raw.length > 240) raw.take(cut) + "…" else raw
                }
        }
        propertiesDialog?.dismiss()
        val builder = AlertDialog.Builder(this).setTitle(R.string.duplicate_scan)
            .setPositiveButton(android.R.string.ok, null)
        if (rows.isEmpty()) builder.setMessage(notice + "\n\n" + getString(R.string.duplicate_none))
        else {
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(8))
                addView(TextView(this@MainActivity).apply {
                    text = notice
                    isSaveEnabled = false
                })
                addView(ListView(this@MainActivity).apply {
                    isSaveEnabled = false
                    adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_list_item_1, rows)
                }, LinearLayout.LayoutParams(-1, dp(240)))
            }
            builder.setView(content)
        }
        val dialog = builder.create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun confirmLocalShare(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,
                                  chosen: List<DirectoryEntry>,visible: List<DirectoryEntry>? = null) {
        if (!allowScopedSnapshot(tab,snapshot) || LocalSharePolicy.mime(chosen,snapshot) == null) return
        val names = chosen.mapIndexed { index,row ->
            "${index+1}. " + DisplayLabel.safe(row.displayName).take(240)
        }.joinToString("\n")
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.share_local)
            .setMessage(getString(R.string.share_local_confirm,chosen.size,names))
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.share_local_continue,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            if (visible != null && selection.selectedVisible(visible,snapshot) != chosen) {
                dialog.dismiss()
                return@setOnClickListener
            }
            consumeScopedDialog(dialog,tab,snapshot) { prepareLocalShare(tab,snapshot,chosen) }
        }
    }

    private fun prepareLocalShare(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,
                                  chosen: List<DirectoryEntry>) {
        if (!allowScopedSnapshot(tab,snapshot) || LocalSharePolicy.mime(chosen,snapshot) == null) return
        val selected = tab.root
        val selectedTrail = tab.trail
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        externalLoading = true
        message = null
        render()
        try {
            task = worker.submit {
                var denied = false
                val prepared = try {
                    SafLocalShare(applicationContext).prepare(selected,selectedTrail.currentId,chosen,snapshot,cancellation)
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || tree != selected ||
                        trail !== selectedTrail || result !== snapshot) return@runOnUiThread
                    loading = false
                    externalLoading = false
                    signal = null
                    task = null
                    if (denied || chosen.any { !previewGrantsPresent(selected,selectedTrail.currentId,it) }) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        render()
                    } else if (prepared == null) {
                        message = R.string.share_local_failed
                        render()
                    } else {
                        render()
                        try {
                            startActivity(Intent.createChooser(prepared,getString(R.string.share_local)))
                        } catch (_: ActivityNotFoundException) {
                            message = R.string.share_local_failed
                            render()
                        } catch (_: SecurityException) {
                            clearDeniedListing()
                            message = R.string.access_denied
                            render()
                        }
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            message = R.string.share_local_failed
            render()
        }
    }

    private fun confirmZipCreation(snapshot: DirectoryResult.Entries, visible: List<DirectoryEntry>) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot)) return
        val chosen = selection.selectedVisible(visible,snapshot)?.toList() ?: return
        if (!ZipCreation.admitted(chosen,snapshot)) {
            message = R.string.zip_create_unsupported
            render()
            return
        }
        val names = chosen.joinToString("\n") { DisplayLabel.safe(it.displayName) }
        val bytes = chosen.sumOf { requireNotNull(it.sizeBytes) }
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.zip_create_title)
            .setMessage(getString(R.string.zip_create_confirm,chosen.size,
                android.text.format.Formatter.formatFileSize(this,bytes),names))
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.zip_create_title,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            if (selection.selectedVisible(visible,snapshot) != chosen) {
                dialog.dismiss()
                return@setOnClickListener
            }
            consumeScopedDialog(dialog,tab,snapshot) { prepareZipCreation(tab,snapshot,chosen) }
        }
    }

    private fun prepareZipCreation(tab: ExplorerTab<Uri>, snapshot: DirectoryResult.Entries,
                                   chosen: List<DirectoryEntry>) {
        if (!allowScopedSnapshot(tab,snapshot) || !ZipCreation.admitted(chosen,snapshot)) return
        val selected = tab.root
        val authority = selected.authority ?: return
        val selectedTrail = tab.trail
        val mime = "application/zip"
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportLoading = true
        exportNotice = null
        message = null
        render()
        try {
            task = worker.submit {
                var denied = false
                val prepared = try {
                    val stager = AppCopyWorkspace.get(applicationContext)
                    val archive = AppZipCreation.stage(applicationContext,selected,selectedTrail.currentId,
                        chosen,snapshot,cancellation,stager,UUID.randomUUID())
                    cancellation.throwIfCanceled()
                    if (chosen.any { !previewGrantsPresent(selected,selectedTrail.currentId,it) })
                        throw SecurityException("ZIP source grant revoked")
                    val request = SafNewDocumentExporter(applicationContext,stager).createIntent("archive.zip",mime)
                    val sources = archive.sources
                    val pending = if (sources == null)
                        PendingExport(archive.receipt,authority,chosen.single().documentId,mime,
                            sourceScope=ExportSourceScope.capture(selected,selectedTrail.currentId,chosen,snapshot))
                    else PendingExport(archive.receipt,null,null,mime,sources,selected,
                        ExportSourceScope.capture(selected,selectedTrail.currentId,chosen,snapshot))
                    pending to request
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || tree != selected ||
                        trail !== selectedTrail || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportLoading = false
                    if (denied || chosen.any { !previewGrantsPresent(selected,selectedTrail.currentId,it) }) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        exportNotice = R.string.export_interrupted
                        render()
                    } else if (prepared == null) {
                        exportNotice = R.string.export_failed
                        render()
                    } else launchExportPicker(prepared.first,prepared.second)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.export_failed
            render()
        }
    }

    private fun showCleanupReview(snapshot: DirectoryResult.Entries, visible: List<DirectoryEntry>) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot)) return
        val chosen = selection.selectedVisible(visible,snapshot) ?: return
        val report = CleanupReview.plan(snapshot,chosen) ?: return
        val rows = report.rows.map { row ->
            val status = when (row.status) {
                CleanupReview.Status.REVIEW_ONLY -> R.string.cleanup_review_only
                CleanupReview.Status.FOLDER -> R.string.cleanup_folder
                CleanupReview.Status.UNKNOWN_TYPE -> R.string.cleanup_type
                CleanupReview.Status.UNKNOWN_SIZE -> R.string.cleanup_size
                CleanupReview.Status.UNSAFE_NAME -> R.string.cleanup_name
                CleanupReview.Status.AMBIGUOUS_NAME -> R.string.cleanup_ambiguous
                CleanupReview.Status.INCOMPLETE_LISTING -> R.string.cleanup_incomplete
            }
            val raw = DisplayLabel.safe(row.entry.displayName)
            val cut = if (raw.length > 240 && Character.isHighSurrogate(raw[239])) 239 else 240
            val name = if (raw.length > 240) raw.take(cut) + "…" else raw
            getString(R.string.batch_row,name,getString(status))
        }
        val notice = getString(R.string.cleanup_notice,report.reviewed,report.excluded,
            report.unselected,formatKnownBytes(report.declaredBytes)) +
            if (report.complete) "" else "\n" + getString(R.string.duplicate_partial)
        propertiesDialog?.dismiss()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
            addView(TextView(this@MainActivity).apply { text = notice })
            addView(ListView(this@MainActivity).apply {
                isSaveEnabled = false
                adapter = ArrayAdapter(this@MainActivity,android.R.layout.simple_list_item_1,rows)
            },LinearLayout.LayoutParams(-1,dp(240)))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.cleanup_title).setView(content)
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun showBatchPreview(snapshot: DirectoryResult.Entries, visible: List<DirectoryEntry>) {
        val activeTab = tabs.active ?: return
        if (!allowScopedSnapshot(activeTab,snapshot)) return
        val peer = copyHint() ?: return
        val observation = passiveResult?.takeIf { it.matches(peer) } ?: return
        if (!listingGrantsPresent(peer.root,peer.trail)) {
            propertiesDialog?.dismiss()
            propertiesDialog = null
            passiveResult = null
            message = R.string.access_denied
            render()
            return
        }
        val target = observation.listing as? DirectoryResult.Entries ?: return
        val chosen = selection.selectedVisible(visible, snapshot) ?: return
        val authority = activeTab.root.authority ?: return
        val targetAuthority = peer.root.authority ?: return
        val plan = BatchCopyPolicy.plan(snapshot, chosen, target, authority == targetAuthority) ?: return
        val rows = plan.rows.map { row ->
            val status = when (row.status) {
                BatchCopyStatus.AVAILABLE_IN_SNAPSHOT -> R.string.batch_available
                BatchCopyStatus.UNSUPPORTED_SOURCE -> R.string.batch_unsupported
                BatchCopyStatus.UNKNOWN_SIZE -> R.string.batch_unknown_size
                BatchCopyStatus.SOURCE_ALIAS -> R.string.batch_alias
                BatchCopyStatus.TARGET_CONFLICT -> R.string.batch_target_conflict
                BatchCopyStatus.BATCH_CONFLICT -> R.string.batch_selection_conflict
                BatchCopyStatus.TARGET_INCOMPLETE -> R.string.batch_incomplete
            }
            val raw = DisplayLabel.safe(row.source.displayName)
            val cut = if (raw.length > 240 && Character.isHighSurrogate(raw[239])) 239 else 240
            val name = if (raw.length > 240) raw.take(cut) + "…" else raw
            getString(R.string.batch_row, name, getString(status))
        }
        val available = plan.rows.count { it.status == BatchCopyStatus.AVAILABLE_IN_SNAPSHOT }
        val size = android.text.format.Formatter.formatFileSize(this, plan.availableBytes)
        val peerIndex = tabs.tabs.indexOfFirst { it.id == peer.id } + 1
        val peerLabel = peer.trail.currentName?.let(DisplayLabel::safe)?.take(80)
            ?.ifBlank { null } ?: getString(R.string.selected_root)
        val notice = getString(R.string.batch_target, peerIndex, peerLabel) + "\n" +
            getString(R.string.batch_notice, available, rows.size, size) +
            (if (snapshot.complete) "" else "\n" + getString(R.string.batch_source_partial)) +
            (if (plan.withinBudget) "" else "\n" + getString(R.string.batch_budget))
        propertiesDialog?.dismiss()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            addView(TextView(this@MainActivity).apply { text = notice })
            addView(ListView(this@MainActivity).apply {
                isSaveEnabled = false
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_list_item_1, rows)
            }, LinearLayout.LayoutParams(-1, dp(240)))
        }
        val stagePlan = BatchStagePlan.create(snapshot,chosen,target)
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.batch_preview)
            .setView(content)
            .setPositiveButton(android.R.string.ok, null)
            .apply {
                if (stagePlan != null) setNeutralButton(R.string.batch_prepare_private,null)
            }.create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        if (stagePlan != null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            if (selection.selectedVisible(visible,snapshot) != chosen ||
                copyHint() !== peer || passiveResult !== observation ||
                !listingGrantsPresent(peer.root,peer.trail)) {
                dialog.dismiss()
                return@setOnClickListener
            }
            consumeScopedDialog(dialog,activeTab,snapshot) {
                confirmBatchPreparation(activeTab,stagePlan)
            }
        }
    }

    private fun confirmBatchPreparation(tab: ExplorerTab<Uri>, plan: BatchStagePlan) {
        if (!allowScopedSnapshot(tab,plan.source)) return
        val count = plan.rows.count { it.status == BatchCopyStatus.AVAILABLE_IN_SNAPSHOT }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.batch_prepare_private)
            .setMessage(getString(R.string.batch_prepare_confirm,count,plan.rows.size))
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.batch_prepare_private,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,plan.source) { prepareBatchCopies(tab,plan) }
        }
    }

    private fun prepareBatchCopies(tab: ExplorerTab<Uri>, plan: BatchStagePlan,resume: Boolean = false,
                                   previous: BatchRunHistory.Record? = null,end: Boolean = false) {
        if (!allowScopedSnapshot(tab,plan.source)) return
        val selectedTrail = tab.trail
        val root = tab.root
        val session = storageSession.capture()
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        val pause = AtomicBoolean(false)
        val stop = AtomicBoolean(false)
        batchPauseRequest = if (end) null else pause
        batchStopRequest = if (end) null else stop
        loading = true
        exportLoading = true
        exportNotice = null
        render()
        val observer = transferObserver(token)
        try {
            task = worker.submit {
                var stale = false
                var denied = false
                var historyFull = false
                var persisted: BatchRunHistory.Record? = null
                val slice = try {
                    val history = AppCopyWorkspace.batchHistory(applicationContext)
                    if (resume != (previous != null) || (end && !resume) ||
                        (previous != null && (previous.id != plan.runId || previous.items != plan.queuedIds)))
                        throw java.io.IOException("Batch history mismatch")
                    if (end) {
                        val stopped = plan.endPaused()
                        persisted = history.transition(requireNotNull(previous),BatchRunHistory.Phase.STOPPED)
                        stopped
                    } else {
                    val current = if (resume) SafRootReader(applicationContext).list(root,cancellation,
                        selectedTrail.currentId,selectedTrail.parentId) else plan.source
                    val observed = current as? DirectoryResult.Entries
                    if (observed == null || !plan.matchesFresh(observed)) {
                        stale = resume
                        denied = current == DirectoryResult.Failure(ListingFailure.DENIED)
                        if (resume) {
                            val stopped = plan.endPaused()
                            persisted = history.transition(requireNotNull(previous),BatchRunHistory.Phase.STALE)
                            stopped
                        } else null
                    } else {
                        val running = if (previous == null) history.begin(plan.runId,plan.queuedIds)
                            else history.transition(previous,BatchRunHistory.Phase.RUNNING)
                        val importer = SafCopyImporter(applicationContext,AppCopyWorkspace.get(applicationContext))
                        val completed = plan.runSlice(observed,resume,
                            { stop.get() || cancellation.isCanceled || !storageSession.current(session) },
                            { pause.get() && !stop.get() }) { entry,id ->
                            if (stop.get() || cancellation.isCanceled || !storageSession.current(session))
                                throw StagedCopy.Cancelled()
                            importer.stage(root,selectedTrail.currentId,entry,observed,id,
                                requireNotNull(entry.sizeBytes),cancellation,observer)
                        }
                        val phase = when {
                            completed.paused -> BatchRunHistory.Phase.PAUSED
                            completed.outcomes.any { it.state == BatchStagePlan.State.CANCELLED } ->
                                BatchRunHistory.Phase.CANCELLED
                            completed.outcomes.any { it.state == BatchStagePlan.State.FAILED } ->
                                BatchRunHistory.Phase.FAILED
                            else -> BatchRunHistory.Phase.FINISHED
                        }
                        persisted = history.transition(running,phase)
                        completed
                    }
                    }
                } catch (_: BatchRunHistory.Capacity) { historyFull = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab ||
                        tree != root || trail !== selectedTrail || result !== plan.source) return@runOnUiThread
                    batchPauseRequest = null
                    batchStopRequest = null
                    loading = false
                    exportLoading = false
                    signal = null
                    task = null
                    if (denied || !storageSession.current(session) || !listingGrantsPresent(root,selectedTrail) ||
                        plan.rows.any { it.status == BatchCopyStatus.AVAILABLE_IN_SNAPSHOT &&
                            !previewGrantsPresent(root,selectedTrail.currentId,it.source) }) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        exportNotice = R.string.export_interrupted
                        render()
                    } else if (stale) {
                        // The paused scope is no longer current. Keep completed
                        // private receipts for recovery; never expose stale rows.
                        result = null
                        exportNotice = R.string.batch_pause_stale
                        load()
                    } else {
                        exportNotice = if (historyFull) R.string.batch_history_full
                            else if (slice == null) R.string.export_failed else null
                        render()
                        if (slice != null) {
                            if (slice.paused) showPausedBatch(tab,plan,slice,requireNotNull(persisted))
                            else showBatchPreparation(tab,plan.source,slice.outcomes)
                        }
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.export_failed
            render()
        }
    }

    private fun showPausedBatch(tab: ExplorerTab<Uri>,plan: BatchStagePlan,slice: BatchStagePlan.Slice,
                                record: BatchRunHistory.Record) {
        if (!slice.paused || !allowScopedSnapshot(tab,plan.source)) return
        val dialog = AlertDialog.Builder(this).setTitle(R.string.batch_pause_title)
            .setMessage(getString(R.string.batch_pause_notice,plan.runId.toString(),
                slice.outcomes.count { it.state == BatchStagePlan.State.PREPARED },
                plan.rows.size-slice.outcomes.size))
            .setNegativeButton(R.string.batch_pause_end,null)
            .setPositiveButton(R.string.batch_pause_resume,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,plan.source) { prepareBatchCopies(tab,plan,resume=true,previous=record) }
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,plan.source) {
                prepareBatchCopies(tab,plan,resume=true,previous=record,end=true)
            }
        }
    }

    private fun showBatchPreparation(tab: ExplorerTab<Uri>, snapshot: DirectoryResult.Entries,
                                     outcomes: List<BatchStagePlan.Outcome>) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        val scope = snapshot.treeIdentity ?: return
        val fingerprints = outcomes.map { item ->
            MergeSourceExclusion.fingerprint(DocumentsContract.buildDocumentUri(
                scope.authority,item.row.source.documentId).toString())
        }.toSet()
        val session = ActiveBatch(tab.id,BatchSaveSession(scope,outcomes,fingerprints))
        batchPublication = session
        render()
        showBatchPublication(tab,snapshot,session)
    }

    private fun showBatchPublication(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,
                                     session: ActiveBatch) {
        if (batchPublication !== session || tab.id != session.tabId ||
            !session.saves.matches(snapshot) || !allowScopedSnapshot(tab,snapshot)) return
        val rows = session.saves.rows
        val labels = rows.map { row ->
            val item = row.outcome
            val status = when (row.state) {
                BatchSaveSession.State.SKIPPED -> R.string.batch_stage_skipped
                BatchSaveSession.State.READY -> R.string.batch_stage_prepared
                BatchSaveSession.State.FAILED_PREPARATION -> R.string.batch_stage_failed
                BatchSaveSession.State.CANCELLED_PREPARATION -> R.string.batch_stage_cancelled
                BatchSaveSession.State.NOT_ATTEMPTED -> R.string.batch_stage_not_attempted
                BatchSaveSession.State.PICKING -> R.string.batch_save_picking
                BatchSaveSession.State.COMMITTED -> R.string.batch_save_committed
                BatchSaveSession.State.FAILED -> R.string.batch_save_failed
                BatchSaveSession.State.CANCELLED -> R.string.batch_save_cancelled
                BatchSaveSession.State.UNRESOLVED -> R.string.export_uncertain
            }
            getString(R.string.batch_row,DisplayLabel.safe(item.row.source.displayName).take(240),
                getString(status)) + (item.operationId?.let { "\n"+it.toString() } ?: "")
        }.toTypedArray()
        lateinit var dialog: AlertDialog
        dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.batch_save_summary,rows.count { it.state == BatchSaveSession.State.COMMITTED },
                rows.size))
            .setItems(labels) { _,index ->
                if (rows.getOrNull(index)?.state != BatchSaveSession.State.READY) return@setItems
                consumeScopedDialog(dialog,tab,snapshot) {
                    if (batchPublication !== session) return@consumeScopedDialog
                    val ticket = session.saves.begin(index,snapshot)
                    if (ticket == null) {
                        exportNotice = R.string.export_interrupted
                        render()
                        return@consumeScopedDialog
                    }
                    val entry = ticket.entry
                    if (!previewGrantsPresent(tab.root,tab.trail.currentId,entry)) {
                        session.saves.fail(ticket,BatchSaveSession.State.FAILED)
                        exportNotice = R.string.export_interrupted
                        render()
                        return@consumeScopedDialog
                    }
                    val authority = requireNotNull(tab.root.authority)
                    val mime = requireNotNull(entry.mimeType)
                    val request = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = mime
                        putExtra(Intent.EXTRA_TITLE,entry.displayName)
                        flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    }
                    launchExportPicker(PendingExport(ticket.receipt,authority,entry.documentId,mime,
                        sourceScope=ExportSourceScope.capture(tab.root,tab.trail.currentId,listOf(entry),snapshot),
                        batchTicket=ticket),request)
                }
            }.setPositiveButton(android.R.string.ok,null)
            .setNeutralButton(R.string.batch_save_end,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) {
                if (batchPublication === session) batchPublication = null
                render()
            }
        }
    }

    private fun showRenamePreview(snapshot: DirectoryResult.Entries, visible: List<DirectoryEntry>) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot)) return
        val chosen = selection.selectedVisible(visible,snapshot)?.takeIf { it.isNotEmpty() } ?: return
        propertiesDialog?.dismiss()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
        }
        content.addView(TextView(this).apply { text = getString(R.string.rename_preview_notice) })
        fun field(label: Int) = EditText(this).apply {
            hint = getString(label)
            contentDescription = getString(label)
            isSingleLine = true
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS

        }
        val findGuard = BoundedEdit(BatchRenamePolicy.MAX_TERM)
        val replaceGuard = BoundedEdit(BatchRenamePolicy.MAX_TERM)
        fun rejectedInput() = findGuard.rejected || replaceGuard.rejected
        val find = field(R.string.rename_find)
        val replacement = field(R.string.rename_replacement)
        val modes = BatchRenamePolicy.Mode.entries
        val mode = Spinner(this).apply {
            contentDescription = getString(R.string.rename_mode)
            isSaveEnabled = false
            adapter = ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_item,
                listOf(getString(R.string.rename_mode_literal),getString(R.string.rename_mode_number),
                    getString(R.string.rename_mode_extension))).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
        }
        val modeNotice = TextView(this).apply { isSaveEnabled = false }
        val status = TextView(this).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            isSaveEnabled = false
        }
        val rows = ArrayAdapter<String>(this,android.R.layout.simple_list_item_1)
        val preview = Button(this).apply { setText(R.string.rename_generate) }
        val recheck = Button(this).apply { setText(R.string.rename_recheck); isEnabled = false }
        var review: BatchRenameReview? = null
        fun invalidateReview() { review = null; recheck.isEnabled = false }
        val rejectedNotice = TextView(this).apply {
            setText(R.string.input_rejected_notice)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = View.GONE
        }
        val acknowledge = Button(this).apply {
            setText(R.string.input_rejected_acknowledge)
            visibility = View.GONE
        }
        fun bind(field: EditText, guard: BoundedEdit) {
            field.filters = arrayOf(InputFilter { _,start,end,dest,dstart,dend ->
                guard.filter(end-start,dest,dstart,dend)?.also {
                    rows.clear()
                    invalidateReview()
                    preview.isEnabled = false
                    rejectedNotice.visibility = View.VISIBLE
                    acknowledge.visibility = View.VISIBLE
                }
            })
        }
        bind(find,findGuard)
        bind(replacement,replaceGuard)
        content.addView(mode)
        content.addView(modeNotice)
        content.addView(rejectedNotice)
        content.addView(acknowledge)
        content.addView(find)
        content.addView(replacement)
        content.addView(preview)
        content.addView(recheck)
        content.addView(status)
        content.addView(ListView(this).apply {
            adapter = rows
            isSaveEnabled = false
        },LinearLayout.LayoutParams(-1,dp(240)))
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.rename_preview)
            .setView(content)
            .setPositiveButton(android.R.string.ok,null)
            .create()
        propertiesDialog = dialog
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                rows.clear()
                invalidateReview()
                status.text = getString(R.string.rename_preview_pending)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        }
        find.addTextChangedListener(watcher)
        replacement.addTextChangedListener(watcher)
        fun applyMode() {
            val selectedMode = modes.getOrNull(mode.selectedItemPosition) ?: return
            rows.clear()
            invalidateReview()
            status.setText(R.string.rename_preview_pending)
            find.visibility = if (selectedMode == BatchRenamePolicy.Mode.EXTENSION) View.GONE else View.VISIBLE
            replacement.visibility = if (selectedMode == BatchRenamePolicy.Mode.NUMBER) View.GONE else View.VISIBLE
            val findLabel = if (selectedMode == BatchRenamePolicy.Mode.NUMBER)
                R.string.rename_number_prefix else R.string.rename_find
            val replacementLabel = if (selectedMode == BatchRenamePolicy.Mode.EXTENSION)
                R.string.rename_extension_value else R.string.rename_replacement
            find.hint = getString(findLabel)
            find.contentDescription = find.hint
            replacement.hint = getString(replacementLabel)
            replacement.contentDescription = replacement.hint
            modeNotice.setText(when (selectedMode) {
                BatchRenamePolicy.Mode.LITERAL -> R.string.rename_literal_notice
                BatchRenamePolicy.Mode.NUMBER -> R.string.rename_number_notice
                BatchRenamePolicy.Mode.EXTENSION -> R.string.rename_extension_notice
            })
        }
        mode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?,view: View?,position: Int,id: Long) {
                applyMode()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {
                rows.clear()
                invalidateReview()
                status.setText(R.string.rename_preview_pending)
            }
        }
        applyMode()
        dialog.setOnDismissListener {
            invalidateReview()
            rows.clear()
            find.text?.clear()
            replacement.text?.clear()
            if (propertiesDialog === dialog) propertiesDialog = null
        }
        acknowledge.setOnClickListener {
            if (propertiesDialog !== dialog || !dialog.isShowing ||
                !allowScopedSnapshot(tab,snapshot) || !rejectedInput()) return@setOnClickListener
            findGuard.acknowledge()
            replaceGuard.acknowledge()
            rejectedNotice.visibility = View.GONE
            acknowledge.visibility = View.GONE
            preview.isEnabled = true
            status.setText(R.string.rename_preview_pending)
        }
        preview.setOnClickListener {
            if (rejectedInput()) return@setOnClickListener
            rows.clear()
            invalidateReview()
            if (propertiesDialog !== dialog || !dialog.isShowing ||
                !allowScopedSnapshot(tab,snapshot)) return@setOnClickListener
            if (selection.selectedVisible(visible,snapshot) != chosen) {
                status.text = getString(R.string.rename_preview_invalid)
                return@setOnClickListener
            }
            if (chosen.any { !previewGrantsPresent(tab.root,tab.trail.currentId,it) }) {
                dialog.dismiss()
                clearDeniedListing()
                message = R.string.access_denied
                render()
                return@setOnClickListener
            }
            val selectedMode = modes.getOrNull(mode.selectedItemPosition) ?: return@setOnClickListener
            val plan = BatchRenamePolicy.plan(snapshot,chosen,
                if (selectedMode == BatchRenamePolicy.Mode.EXTENSION) "" else find.text.toString(),
                if (selectedMode == BatchRenamePolicy.Mode.NUMBER) "" else replacement.text.toString(),
                selectedMode)
            if (plan == null) {
                status.text = getString(R.string.rename_preview_invalid)
                return@setOnClickListener
            }
            fun label(value: String): String {
                val raw = DisplayLabel.safe(value)
                val cut = if (raw.length > 160 && Character.isHighSurrogate(raw[159])) 159 else 160
                return if (raw.length > 160) raw.take(cut)+"…" else raw
            }
            val captured = BatchRenameReview.capture(snapshot,plan)
            review = captured
            recheck.isEnabled = captured != null
            rows.addAll(plan.map { row ->
                val description = when (captured?.dependency(row)) {
                    BatchRenameReview.Dependency.CYCLE -> R.string.rename_cycle
                    BatchRenameReview.Dependency.OCCUPIED_BY_SELECTED -> R.string.rename_dependency
                    BatchRenameReview.Dependency.AMBIGUOUS_NAME -> R.string.rename_ambiguous
                    null -> when (row.status) {
                    BatchRenameStatus.UNCHANGED -> R.string.rename_unchanged
                    BatchRenameStatus.INVALID_NAME -> R.string.rename_invalid_name
                    BatchRenameStatus.UNSUPPORTED_SOURCE -> R.string.batch_unsupported
                    BatchRenameStatus.SAME_KEY -> R.string.rename_same_key
                    BatchRenameStatus.EXISTING_CONFLICT -> R.string.batch_target_conflict
                    BatchRenameStatus.BATCH_CONFLICT -> R.string.batch_selection_conflict
                    BatchRenameStatus.INCOMPLETE -> R.string.batch_incomplete
                    BatchRenameStatus.AVAILABLE_IN_SNAPSHOT -> R.string.batch_available
                    }
                }
                getString(R.string.rename_row,label(row.source.displayName),
                    row.proposed?.let(::label) ?: getString(R.string.rename_no_proposal),getString(description))
            })
            status.text = getString(R.string.rename_summary,
                plan.count { it.status == BatchRenameStatus.AVAILABLE_IN_SNAPSHOT },plan.size)
        }
        recheck.setOnClickListener {
            val captured = review ?: return@setOnClickListener
            if (rejectedInput() || selection.selectedVisible(visible,snapshot) != chosen)
                return@setOnClickListener
            consumeScopedDialog(dialog,tab,snapshot) { recheckRenameReview(tab,snapshot,captured) }
        }
        dialog.show()
    }

    private fun recheckRenameReview(tab: ExplorerTab<Uri>, snapshot: DirectoryResult.Entries,
                                    review: BatchRenameReview) {
        if (!allowScopedSnapshot(tab,snapshot) || !review.matches(snapshot)) return
        val root = tab.root
        val trailAtStart = tab.trail
        val session = storageSession.capture()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        scanLoading = true
        message = null
        render()
        try {
            task = worker.submit {
                val current = try {
                    SafRootReader(applicationContext).list(root,cancellation,
                        trailAtStart.currentId,trailAtStart.parentId)
                } catch (_: Exception) { DirectoryResult.Failure(ListingFailure.UNAVAILABLE) }
                val matches = current is DirectoryResult.Entries && review.matches(current)
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || tree != root ||
                        trail !== trailAtStart || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    scanLoading = false
                    if (!storageSession.current(session) ||
                        current == DirectoryResult.Failure(ListingFailure.DENIED) ||
                        !listingGrantsPresent(root,trailAtStart) ||
                        review.rows.any { !previewGrantsPresent(root,trailAtStart.currentId,it.source) }) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        render()
                    } else if (!matches) {
                        // Do not retain the stale listing or plan after a mismatch.
                        result = null
                        selection.end()
                        exportNotice = R.string.rename_recheck_stale
                        load()
                    } else {
                        exportNotice = R.string.rename_recheck_same
                        render()
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.rename_recheck_stale
            render()
        }
    }

    private fun copyHint(): ExplorerTab<Uri>? {
        val pair = panePair()
        val id = tabs.active?.id
        val peer = id?.let { pair?.other(it) }
        return peerPickerHint(id, pair, tabs.tabs.firstOrNull { it.id == peer }, passiveResult)
    }

    private fun peerTransferAvailable(): Boolean =
        packageName == "com.decopa.filerion.connecttest" &&
            checkSelfPermission(android.Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED

    private fun clipboardAvailable(): ScopedCopyIntent<Uri>? {
        val remembered = copyClipboard ?: return null
        if (!active || !remembered.sourceOpen(tabs.tabs) ||
            !previewGrantsPresent(remembered.root,remembered.parentId,remembered.entry)) {
            copyClipboard = null
            return null
        }
        return remembered
    }

    private fun rememberCopy(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,entry: DirectoryEntry) {
        if (!allowScopedSnapshot(tab,snapshot) || !ExportPolicy.eligible(entry,snapshot)) return
        copyClipboard = null
        val root = tab.root
        val parent = tab.trail.currentId
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        previewLoading = true
        message = null
        render()
        try {
            task = worker.submit {
                var denied = false
                val copied = try {
                    val evidence = SafChecksumReader(applicationContext).read(root,parent,entry,snapshot,cancellation)
                    ScopedCopyIntent.create(tab,snapshot,entry,evidence)
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    previewLoading = false
                    if (denied || !previewGrantsPresent(root,parent,entry)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                    } else if (copied == null) message = R.string.clipboard_failed
                    else {
                        copyClipboard = copied
                        message = R.string.clipboard_ready
                    }
                    render()
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            message = R.string.clipboard_failed
            render()
        }
    }

    private fun confirmClipboardPaste(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,
                                      copied: ScopedCopyIntent<Uri>) {
        if (!allowScopedSnapshot(tab,snapshot) || clipboardAvailable() !== copied) return
        val dialog = AlertDialog.Builder(this).setTitle(R.string.clipboard_paste)
            .setMessage(getString(R.string.clipboard_confirm,DisplayLabel.safe(copied.entry.displayName),
                android.text.format.Formatter.formatFileSize(this,copied.evidence.bytes)))
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.export_prepare,null).create()
        propertiesDialog?.dismiss()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) { prepareClipboardPaste(tab,snapshot,copied) }
        }
    }

    private fun prepareClipboardPaste(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,
                                      copied: ScopedCopyIntent<Uri>) {
        if (!allowScopedSnapshot(tab,snapshot) || clipboardAvailable() !== copied) return
        val authority = copied.root.authority ?: return
        val mime = copied.entry.mimeType ?: return
        val targetRoot = tab.root
        val targetTrail = tab.trail
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        selection.end()
        loading = true
        exportLoading = true
        exportNotice = null
        message = null
        render()
        try {
            task = worker.submit {
                var denied = false
                val prepared = try {
                    val stager = AppCopyWorkspace.get(applicationContext)
                    val receipt = stager.stageScopedExpectedEvidence(UUID.randomUUID(),ExportPolicy.MAX_BYTES,
                        copied.evidence,{ cancellation.isCanceled }) { consume ->
                        SafScopedReader(applicationContext).read(copied.root,copied.parentId,copied.entry,
                            copied.snapshot,cancellation) { open,stopped,observed ->
                            if (observed != null && observed != copied.evidence.bytes)
                                throw java.io.IOException("Clipboard source length changed")
                            consume(open,stopped)
                        }
                    }
                    val exporter = SafNewDocumentExporter(applicationContext,stager)
                    val initial = exporter.initialDirectory(targetRoot,targetTrail.currentId,cancellation)
                    val request = exporter.createIntent(copied.entry.displayName,mime,initial)
                    cancellation.throwIfCanceled()
                    PendingExport(receipt,authority,copied.entry.documentId,mime,
                        sourceScope=ExportSourceScope.capture(copied.root,copied.parentId,
                            listOf(copied.entry),copied.snapshot)) to request
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || result !== snapshot ||
                        tree != targetRoot || trail !== targetTrail) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportLoading = false
                    val stillAvailable = clipboardAvailable() === copied
                    copyClipboard = null
                    if (denied || !stillAvailable) {
                        message = R.string.access_denied
                        exportNotice = R.string.export_interrupted
                        render()
                    } else if (prepared == null) {
                        exportNotice = R.string.clipboard_failed
                        render()
                    } else launchExportPicker(prepared.first,prepared.second)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.clipboard_failed
            render()
        }
    }

    private fun confirmCopy(entry: DirectoryEntry, snapshot: DirectoryResult.Entries, peerTransfer: Boolean = false) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot) || !ExportPolicy.eligible(entry,snapshot)) return
        if (peerTransfer && !peerTransferAvailable()) return
        val hint = if (peerTransfer) null else copyHint()
        val warning = if (peerTransfer) getString(R.string.peer_send_local_confirm, DisplayLabel.safe(entry.displayName))
            else getString(R.string.export_warning, DisplayLabel.safe(entry.displayName)) +
                if (hint == null) "" else "\n\n" + getString(R.string.export_peer_hint)
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (peerTransfer) R.string.peer_send_local else R.string.export_copy)
            .setMessage(warning)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.export_prepare,null)
            .create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) { prepareCopy(entry,snapshot,hint,peerTransfer) }
        }
    }

    private fun discoverVirtualFormats(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,
                                       entry: DirectoryEntry) {
        if (!allowScopedEntry(tab,snapshot,entry) || entry.virtualDocument != true || entry.isDirectory) return
        val selected = tab.root
        val selectedTrail = tab.trail
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportNotice = null
        render()
        try {
            task = worker.submit {
                var denied = false
                val offers = try {
                    com.decopa.filerion.storage.SafVirtualRepresentation(applicationContext)
                        .offers(selected,selectedTrail.currentId,entry,snapshot,cancellation)
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab ||
                        tree != selected || trail !== selectedTrail || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    if (denied || !previewGrantsPresent(selected,selectedTrail.currentId,entry)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        render()
                    } else if (offers.isNullOrEmpty()) {
                        exportNotice = R.string.virtual_document_unavailable
                        render()
                    } else {
                        render()
                        val dialog = AlertDialog.Builder(this).setTitle(R.string.virtual_document_choose)
                            .setItems(offers.toTypedArray()) { _,_ -> }
                            .setNegativeButton(android.R.string.cancel,null).create()
                        propertiesDialog = dialog
                        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
                        dialog.show()
                        dialog.listView.setOnItemClickListener { _,_,index,_ ->
                            val mime = offers.getOrNull(index) ?: return@setOnItemClickListener
                            consumeScopedDialog(dialog,tab,snapshot) {
                                confirmVirtualCopy(tab,snapshot,entry,mime)
                            }
                        }
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.virtual_document_unavailable
            render()
        }
    }

    private fun confirmVirtualCopy(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,
                                   entry: DirectoryEntry,mime: String) {
        if (!allowScopedEntry(tab,snapshot,entry)) return
        val dialog = AlertDialog.Builder(this).setTitle(R.string.virtual_document_choose)
            .setMessage(getString(R.string.virtual_document_confirm,DisplayLabel.safe(entry.displayName),mime))
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.export_prepare,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) { prepareVirtualCopy(tab,snapshot,entry,mime) }
        }
    }

    private fun prepareVirtualCopy(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,
                                   entry: DirectoryEntry,mime: String) {
        if (!allowScopedEntry(tab,snapshot,entry) || entry.virtualDocument != true) return
        val selected = tab.root
        val selectedTrail = tab.trail
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportLoading = true
        exportNotice = null
        message = null
        render()
        val observer = transferObserver(token)
        try {
            task = worker.submit {
                var denied = false
                val prepared = try {
                    val stager = AppCopyWorkspace.get(applicationContext)
                    val (receipt,exclusion) = com.decopa.filerion.storage.SafVirtualRepresentation(applicationContext)
                        .stage(stager,selected,selectedTrail.currentId,entry,snapshot,mime,cancellation,observer)
                    val request = SafNewDocumentExporter(applicationContext,stager).createIntent(
                        com.decopa.filerion.core.VirtualRepresentation.name(mime),mime)
                    val scope = ExportSourceScope.capture(selected,selectedTrail.currentId,listOf(entry),snapshot)
                    cancellation.throwIfCanceled()
                    PendingExport(receipt,null,null,mime,mergeSources=exclusion,mergeRoot=selected,
                        sourceScope=scope) to request
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab ||
                        tree != selected || trail !== selectedTrail || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportLoading = false
                    if (denied || !previewGrantsPresent(selected,selectedTrail.currentId,entry)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        exportNotice = R.string.export_interrupted
                        render()
                    } else if (prepared == null) {
                        exportNotice = R.string.virtual_document_unavailable
                        render()
                    } else launchExportPicker(prepared.first,prepared.second)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.virtual_document_unavailable
            render()
        }
    }

    private fun prepareCopy(entry: DirectoryEntry, snapshot: DirectoryResult.Entries,
                            proposedHint: ExplorerTab<Uri>?, peerTransfer: Boolean = false) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot) || !ExportPolicy.eligible(entry,snapshot)) return
        val selected = tab.root
        val authority = selected.authority ?: return
        val mime = entry.mimeType ?: return
        val selectedTrail = tab.trail
        if (peerTransfer && !peerTransferAvailable()) return
        val hint = if (peerTransfer) null else proposedHint?.takeIf { it === copyHint() }
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportLoading = true
        exportNotice = null
        message = null
        render()
        val observer = transferObserver(token)
        try {
            task = worker.submit {
                var denied = false
                val prepared = try {
                    val stager = AppCopyWorkspace.get(applicationContext)
                    val receipt = SafCopyImporter(applicationContext, stager).stage(selected,
                        selectedTrail.currentId, entry, snapshot, UUID.randomUUID(), ExportPolicy.MAX_BYTES, cancellation, observer)
                    val request = if (peerTransfer) null else {
                        val exporter = SafNewDocumentExporter(applicationContext, stager)
                        val initial = hint?.let {
                            exporter.initialDirectory(it.root, it.trail.currentId, cancellation)
                        }
                        exporter.createIntent(entry.displayName, mime, initial)
                    }
                    cancellation.throwIfCanceled()
                    PendingExport(receipt, authority, entry.documentId, mime,
                        sourceScope=ExportSourceScope.capture(selected,selectedTrail.currentId,listOf(entry),snapshot)) to request
                } catch (_: SecurityException) {
                    denied = true
                    null
                } catch (_: Exception) {
                    null
                }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || tree != selected ||
                        trail !== selectedTrail || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportLoading = false
                    if (denied || !isGrantedTree(selected)) {
                        // Keep verified private stages under the existing recovery flow.
                        clearDeniedListing()
                        message = R.string.access_denied
                        exportNotice = R.string.export_interrupted
                        render()
                    } else if (prepared == null) {
                        exportNotice = R.string.export_failed
                        render()
                    } else if (peerTransfer) {
                        if (peerTransferAvailable()) {
                            // The extra is only a selection hint, not file or network authority.
                            startActivity(Intent(this,PeerTransferActivity::class.java).putExtra(
                                PeerTransferActivity.EXTRA_COPY,prepared.first.receipt.operationId.toString())
                                .putExtra(PeerTransferActivity.EXTRA_NAME,entry.displayName)
                                .putExtra(PeerTransferActivity.EXTRA_MIME,mime))
                        } else {
                            exportNotice = R.string.connect_offline
                            render()
                        }
                    } else launchExportPicker(prepared.first, requireNotNull(prepared.second))
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.export_failed
            render()
        }
    }

    @Suppress("DEPRECATION")
    private fun launchExportPicker(pending: PendingExport, request: Intent) {
        fun failedBatchLaunch() {
            pending.batchTicket?.let { batchPublication?.saves?.fail(it,BatchSaveSession.State.FAILED) }
        }
        if (pending.batchTicket == null) batchPublication = null
        if (!active || pickerOpen || !exportSession.begin(pending)) {
            failedBatchLaunch()
            exportNotice = R.string.export_interrupted
            render()
            return
        }
        val requestCode = pickerRequestCodes.allocate()
        if (requestCode == null) {
            exportSession.clear()
            failedBatchLaunch()
            exportNotice = R.string.export_interrupted
            render()
            return
        }
        pickerOpen = true
        try {
            startActivityForResult(request, requestCode)
        } catch (_: RuntimeException) {
            pickerRequestCodes.clear()
            exportSession.clear()
            pickerOpen = false
            failedBatchLaunch()
            exportNotice = R.string.export_failed
        }
        render()
    }

    private fun performExport(pending: PendingExport, target: Intent) {
        if (!active || loading || pickerOpen ||
            (pending.batchTicket != null && batchPublication?.saves?.owns(pending.batchTicket) != true)) {
            pending.batchTicket?.let { batchPublication?.saves?.fail(it,BatchSaveSession.State.FAILED) }
            exportNotice = R.string.export_interrupted
            render()
            return
        }
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportLoading = true
        exportNotice = null
        render()
        val observer = transferObserver(token)
        val session = storageSession.capture()
        try {
            task = worker.submit {
                val outcome = try {
                    val exporter = SafNewDocumentExporter(applicationContext, AppCopyWorkspace.get(applicationContext))
                    val scope = pending.sourceScope
                    val sourceGuard = scope?.let {
                        com.decopa.filerion.storage.SafExportSourceGuard(applicationContext,it,cancellation)
                    }
                    fun sourceGranted(): Boolean = storageSession.current(session) &&
                        (sourceGuard?.grantsPresent() ?: true)
                    if (!sourceGranted()) throw SecurityException("Export source grant revoked")
                    sourceGuard?.requireCurrentContainment()
                    if (!sourceGranted()) throw SecurityException("Export source grant revoked")
                    val confirmed = if (pending.recoveryExclusion != null) {
                        exporter.exportMergedCreated(pending.receipt,target,pending.recoveryExclusion,
                            pending.mime,cancellation,::sourceGranted,observer)
                    } else if (pending.mergeSources != null) {
                        exporter.exportMergedCreated(pending.receipt,target,pending.mergeSources,
                            pending.mime,cancellation,::sourceGranted,observer)
                    } else if (pending.authority == null && pending.sourceId == null)
                        exporter.exportPrivateCreatedWithCancellation(pending.receipt,target,pending.mime,
                            cancellation,{ !sourceGranted() },observer)
                    else exporter.exportCreated(pending.receipt,target,requireNotNull(pending.authority),
                        requireNotNull(pending.sourceId),pending.mime,cancellation,::sourceGranted,observer,
                        pending.batchTicket?.excludedTargets ?: pending.folderExclusions)
                    R.string.export_completed to confirmed
                } catch (_: Exception) {
                    // Only report confirmed success from the actual receipt.
                    // A publication intent or unreadable journal requires
                    // explicit recovery review, never a blind retry.
                    val phase = try {
                        AppCopyWorkspace.get(applicationContext).checkpoint(pending.receipt.operationId)
                            ?.takeIf { it.evidence == pending.receipt.evidence }?.progress?.phase
                    } catch (_: Exception) { null }
                    (if (phase == CopyPhase.VERIFIED) R.string.export_failed
                    else R.string.export_uncertain) to null
                }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token)) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportLoading = false
                    exportNotice = outcome.first
                    pending.batchTicket?.let { ticket ->
                        batchPublication?.saves?.let { saves ->
                            val confirmed = outcome.second
                            if (confirmed != null) {
                                if (!saves.finish(ticket,confirmed)) exportNotice = R.string.export_uncertain
                            } else saves.fail(ticket,if (outcome.first == R.string.export_failed)
                                BatchSaveSession.State.FAILED else BatchSaveSession.State.UNRESOLVED)
                        }
                    }
                    if (tree != null && result == null) load() else render()
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.export_failed
            render()
        }
    }

    private fun confirmExternal(entry: DirectoryEntry, snapshot: DirectoryResult.Entries) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot) || !ExternalViewPolicy.eligible(entry,snapshot)) return
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.open_external)
            .setMessage(getString(R.string.external_warning, DisplayLabel.safe(entry.displayName)))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.external_continue,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) { preview(entry,snapshot,mode=PreviewMode.EXTERNAL) }
        }
    }

    private enum class PreviewMode { TEXT, LITERAL_SOURCE, UTF16_TEXT, JSON, CSV, CSV_SEMICOLON, SUBTITLE, SUBTITLE_WINDOWS1254, IMAGE, PDF, DOCX_TEXT, OFFICE_TEXT, EPUB_TEXT, AUDIO, VIDEO, EXTERNAL, ZIP, TAR, DRAFT, HEX, BINARY_SEARCH, SQLITE, APK, OFFICE_PACKAGE, GIT_HEAD, CHECKSUM, SPLIT_MANIFEST, SPLIT_IMPORT, SPLIT_PART_CHECK, SPLIT_SET_CHECK, WORKSPACE_PRESET, CHECKSUM_MANIFEST_FILE, GIT_OBJECT, GIT_PACKED_REFS, GIT_LOOSE_REF, WAVE_HEADER, FLAC_HEADER }

    private data class ManifestFileCheck(val source: DirectoryEntry, val evidence: StagedCopyEvidence)

    private data class ImportedPartCheck(val manifestEntry: DirectoryEntry,
                                         val manifest: SplitMerge.Manifest, val index: Int)

    private data class ImportedSetCheck(val manifest: SplitMerge.Manifest,
                                        val entries: List<DirectoryEntry>)

    private sealed interface PreviewContent {
        data class Text(val value: TextPreview) : PreviewContent
        data class Subtitle(val value: SubtitlePreview.Observation) : PreviewContent
        data class Csv(val value: CsvPreview.Observation) : PreviewContent
        data class Json(val value: JsonPreview.Observation) : PreviewContent
        data class Hex(val value: HexPreview) : PreviewContent
        data class ByteSearch(val value: BinarySearch.Result) : PreviewContent
        data class Checksum(val value: StagedCopyEvidence) : PreviewContent
        data class ManifestFileResult(val outcome: ChecksumManifest.Outcome) : PreviewContent
        data class SplitManifest(val value: SplitMerge.Manifest) : PreviewContent
        data class ImportedManifest(val value: SplitMerge.Manifest) : PreviewContent
        data class WorkspacePreset(val value: WorkspaceViewPreset) : PreviewContent
        data class ImportedPartResult(val matches: Boolean, val index: Int) : PreviewContent
        data class ImportedSetResult(val matches: Boolean) : PreviewContent
        data class Sqlite(val value: SqliteHeader) : PreviewContent
        data class Wave(val value: WaveHeaderPreview.Header) : PreviewContent
        data class Flac(val value: FlacStreamInfoPreview.Header) : PreviewContent
        data class Apk(val value: ArchivePreviewObservation<ApkLayout>) : PreviewContent
        data class Office(val value: ArchivePreviewObservation<OfficePackagePreview.Layout>) : PreviewContent
        data class GitHead(val value: GitHeadPreview.Head) : PreviewContent
        data class GitLooseRef(val value: GitHeadPreview.LooseRef) : PreviewContent
        data class GitObject(val value: GitLooseObject.Observation) : PreviewContent
        data class GitPackedRefs(val value: GitPackedRefsPreview.Observation) : PreviewContent
        data class Image(val value: ImageObservation) : PreviewContent
        data class Pdf(val value: PdfObservation) : PreviewContent
        data class DocxText(val value: TextPreview) : PreviewContent
        data class EpubText(val value: ArchivePreviewObservation<EpubTextPreview.Chapter>) : PreviewContent
        data class OfficeText(val value: ArchivePreviewObservation<OfficePartTextPreview.Part>) : PreviewContent
        data class Audio(val value: android.os.ParcelFileDescriptor,
                         val timeline: SubtitlePreview.Timeline? = null) : PreviewContent
        data class External(val intent: Intent) : PreviewContent
        data class Zip(val value: ArchivePreviewObservation<List<ZipMember>>) : PreviewContent
        data class Tar(val value: ArchivePreviewObservation<List<TarMember>>) : PreviewContent
        data class Draft(val value: TextDraft) : PreviewContent
    }

    private fun preview(entry: DirectoryEntry, snapshot: DirectoryResult.Entries,
                        mode: PreviewMode = PreviewMode.TEXT, partCheck: ImportedPartCheck? = null,
                        setCheck: ImportedSetCheck? = null, manifestCheck: ManifestFileCheck? = null,
                        pdfPage: Int = 0, pdfApproved: StagedCopyEvidence? = null,
                        epubChapter: Int = 0, epubApproved: StagedCopyEvidence? = null,
                        officePart: Int = 0, officeApproved: StagedCopyEvidence? = null,
                        videoSubtitle: DirectoryEntry? = null, subtitleEncoding: SubtitlePreview.Encoding = SubtitlePreview.Encoding.UTF8,
                        bytePattern: String? = null) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot)) return
        val selected = tab.root
        val eligible = when (mode) {
            PreviewMode.TEXT -> PlainTextPreview.eligible(entry, snapshot)
            PreviewMode.LITERAL_SOURCE -> PlainTextPreview.literalSourceEligible(entry,snapshot)
            PreviewMode.UTF16_TEXT -> PlainTextPreview.eligible(entry,snapshot) ||
                PlainTextPreview.literalSourceEligible(entry,snapshot)
            PreviewMode.JSON -> JsonPreview.eligible(entry,snapshot)
            PreviewMode.CSV, PreviewMode.CSV_SEMICOLON -> CsvPreview.eligible(entry,snapshot)
            PreviewMode.SUBTITLE, PreviewMode.SUBTITLE_WINDOWS1254 -> SubtitlePreview.eligible(entry,snapshot)
            PreviewMode.HEX -> BinaryPreview.eligible(entry,snapshot)
            PreviewMode.BINARY_SEARCH -> BinaryPreview.eligible(entry,snapshot) &&
                bytePattern?.let(BinarySearch::validPattern) == true
            PreviewMode.CHECKSUM -> FileChecksum.eligible(entry,snapshot)
            PreviewMode.CHECKSUM_MANIFEST_FILE -> manifestCheck?.let {
                ChecksumManifest.importEligible(entry,it.source,snapshot) &&
                    ChecksumManifest.generate(it.evidence,it.source,snapshot) != null
            } == true
            PreviewMode.SPLIT_MANIFEST -> SplitManifestPreview.eligible(entry,snapshot)
            PreviewMode.SPLIT_IMPORT -> SplitManifestImport.eligible(entry,snapshot)
            PreviewMode.WORKSPACE_PRESET -> WorkspaceViewPreset.eligible(entry,snapshot)
            PreviewMode.SPLIT_SET_CHECK -> setCheck?.let {
                SplitManifestImport.setEligible(entry,it.entries,snapshot,it.manifest)
            } == true
            PreviewMode.SPLIT_PART_CHECK -> partCheck?.let { check ->
                check.manifest.parts.getOrNull(check.index)?.let {
                    SplitManifestImport.partEligible(check.manifestEntry,entry,snapshot,it)
                }
            } == true
            PreviewMode.SQLITE -> SqliteHeaderPreview.eligible(entry,snapshot)
            PreviewMode.WAVE_HEADER -> WaveHeaderPreview.eligible(entry,snapshot)
            PreviewMode.FLAC_HEADER -> FlacStreamInfoPreview.eligible(entry,snapshot)
            PreviewMode.APK -> ApkLayoutPreview.eligible(entry,snapshot)
            PreviewMode.OFFICE_PACKAGE -> OfficePackagePreview.kind(entry,snapshot) != null
            PreviewMode.GIT_HEAD -> GitHeadPreview.eligible(entry,snapshot)
            PreviewMode.GIT_LOOSE_REF -> GitHeadPreview.looseRefName(entry,snapshot,tab.trail) != null
            PreviewMode.GIT_PACKED_REFS -> GitPackedRefsPreview.eligible(entry,snapshot,tab.trail)
            PreviewMode.GIT_OBJECT -> GitLooseObject.expectedId(entry,snapshot,tab.trail) != null
            PreviewMode.IMAGE -> ImagePreviewPolicy.eligible(entry, snapshot)
            PreviewMode.PDF -> PdfPreviewPolicy.eligible(entry,snapshot)
            PreviewMode.DOCX_TEXT -> DocxTextPreview.eligible(entry,snapshot)
            PreviewMode.OFFICE_TEXT -> OfficePartTextPreview.eligible(entry,snapshot)
            PreviewMode.EPUB_TEXT -> EpubTextPreview.eligible(entry,snapshot)
            PreviewMode.AUDIO -> AudioPreviewPolicy.eligible(entry,snapshot)
            PreviewMode.VIDEO -> AudioPreviewPolicy.videoEligible(entry,snapshot)
            PreviewMode.EXTERNAL -> ExternalViewPolicy.eligible(entry, snapshot)
            PreviewMode.ZIP -> ZipPreviewPolicy.eligible(entry, snapshot)
            PreviewMode.TAR -> TarArchive.eligible(entry,snapshot)
            PreviewMode.DRAFT -> TextDraftPolicy.eligible(entry, snapshot)
        }
        if (!eligible || (videoSubtitle != null && (mode != PreviewMode.VIDEO ||
            !SubtitlePreview.playbackEligible(videoSubtitle,snapshot)))) return
        if (!allowScopedEntry(tab,snapshot,entry) ||
            (videoSubtitle != null && !allowScopedEntry(tab,snapshot,videoSubtitle))) return
        val tabId = tab.id
        val selectedTrail = tab.trail
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        previewLoading = true
        externalLoading = mode == PreviewMode.EXTERNAL
        message = null
        render()
        val unavailable = when (mode) {
            PreviewMode.TEXT, PreviewMode.LITERAL_SOURCE -> R.string.preview_unavailable
            PreviewMode.UTF16_TEXT -> R.string.utf16_preview_failed
            PreviewMode.JSON -> R.string.json_preview_unavailable
            PreviewMode.CSV, PreviewMode.CSV_SEMICOLON -> R.string.csv_preview_unavailable
            PreviewMode.SUBTITLE, PreviewMode.SUBTITLE_WINDOWS1254 -> R.string.subtitle_preview_unavailable
            PreviewMode.HEX -> R.string.hex_preview_unavailable
            PreviewMode.BINARY_SEARCH -> R.string.binary_search_failed
            PreviewMode.CHECKSUM -> R.string.checksum_unavailable
            PreviewMode.CHECKSUM_MANIFEST_FILE -> R.string.manifest_file_unavailable
            PreviewMode.SPLIT_MANIFEST -> R.string.split_manifest_unavailable
            PreviewMode.SPLIT_IMPORT -> R.string.split_import_unavailable
            PreviewMode.WORKSPACE_PRESET -> R.string.workspace_views_import_failed
            PreviewMode.SPLIT_PART_CHECK -> R.string.split_verify_unavailable
            PreviewMode.SPLIT_SET_CHECK -> R.string.split_set_unavailable
            PreviewMode.SQLITE -> R.string.sqlite_header_unavailable
            PreviewMode.WAVE_HEADER -> R.string.wave_header_unavailable
            PreviewMode.FLAC_HEADER -> R.string.flac_header_unavailable
            PreviewMode.APK -> R.string.apk_layout_unavailable
            PreviewMode.OFFICE_PACKAGE -> R.string.office_package_unavailable
            PreviewMode.GIT_HEAD -> R.string.git_head_unavailable
            PreviewMode.GIT_LOOSE_REF -> R.string.git_loose_ref_unavailable
            PreviewMode.GIT_PACKED_REFS -> R.string.git_packed_refs_unavailable
            PreviewMode.GIT_OBJECT -> R.string.git_object_unavailable
            PreviewMode.IMAGE -> R.string.image_preview_unavailable
            PreviewMode.PDF -> R.string.pdf_preview_unavailable
            PreviewMode.DOCX_TEXT -> R.string.docx_text_unavailable
            PreviewMode.OFFICE_TEXT -> R.string.office_text_unavailable
            PreviewMode.EPUB_TEXT -> R.string.epub_text_unavailable
            PreviewMode.AUDIO -> R.string.audio_preview_unavailable
            PreviewMode.VIDEO -> R.string.video_preview_unavailable
            PreviewMode.EXTERNAL -> R.string.external_unavailable
            PreviewMode.ZIP -> R.string.zip_preview_unavailable
            PreviewMode.TAR -> R.string.tar_unavailable
            PreviewMode.DRAFT -> R.string.draft_unavailable
        }
        try {
            task = worker.submit {
                var failure = unavailable
                val preview = try {
                    when (mode) {
                        PreviewMode.TEXT -> PreviewContent.Text(SafTextReader(applicationContext)
                            .read(selected, selectedTrail.currentId, entry, snapshot, cancellation))
                        PreviewMode.LITERAL_SOURCE -> PreviewContent.Text(SafTextReader(applicationContext)
                            .readLiteralSource(selected,selectedTrail.currentId,entry,snapshot,cancellation))
                        PreviewMode.UTF16_TEXT -> PreviewContent.Text(SafTextReader(applicationContext)
                            .readUtf16(selected,selectedTrail.currentId,entry,snapshot,cancellation))
                        PreviewMode.JSON -> PreviewContent.Json(SafJsonReader(applicationContext)
                            .read(selected,selectedTrail.currentId,entry,snapshot,cancellation))
                        PreviewMode.CSV, PreviewMode.CSV_SEMICOLON ->
                            PreviewContent.Csv(SafCsvReader(applicationContext)
                                .read(selected,selectedTrail.currentId,entry,snapshot,cancellation,
                                    if (mode == PreviewMode.CSV) CsvPreview.Separator.COMMA
                                    else CsvPreview.Separator.SEMICOLON))
                        PreviewMode.SUBTITLE, PreviewMode.SUBTITLE_WINDOWS1254 ->
                            PreviewContent.Subtitle(SafSubtitleReader(applicationContext)
                                .read(selected,selectedTrail.currentId,entry,snapshot,cancellation,
                                    if (mode == PreviewMode.SUBTITLE) SubtitlePreview.Encoding.UTF8
                                    else SubtitlePreview.Encoding.WINDOWS1254))
                        PreviewMode.CHECKSUM -> PreviewContent.Checksum(SafChecksumReader(applicationContext)
                            .read(selected,selectedTrail.currentId,entry,snapshot,cancellation))
                        PreviewMode.CHECKSUM_MANIFEST_FILE -> {
                            val check = requireNotNull(manifestCheck)
                            PreviewContent.ManifestFileResult(SafScopedReader(applicationContext)
                                .read(selected,selectedTrail.currentId,entry,snapshot,cancellation) { open,stopped,size ->
                                    ChecksumManifest.compareFile(check.evidence,check.source,entry,snapshot,size,open,stopped)
                                })
                        }
                        PreviewMode.SPLIT_SET_CHECK -> {
                            val check = requireNotNull(setCheck)
                            val matches = SafSplitManifestReader(applicationContext).verifyImportedSet(
                                selected,selectedTrail.currentId,entry,check.entries,snapshot,cancellation,check.manifest)
                            PreviewContent.ImportedSetResult(matches)
                        }
                        PreviewMode.SPLIT_PART_CHECK -> {
                            val check = requireNotNull(partCheck)
                            PreviewContent.ImportedPartResult(SafSplitManifestReader(applicationContext)
                                .verifyImportedPart(selected,selectedTrail.currentId,check.manifestEntry,
                                    entry,snapshot,cancellation,check.manifest,check.index),check.index)
                        }
                        PreviewMode.WORKSPACE_PRESET -> PreviewContent.WorkspacePreset(
                            SafScopedReader(applicationContext).read(selected,selectedTrail.currentId,entry,snapshot,cancellation) {
                                open,stopped,size -> WorkspaceViewPreset.read(open,size,stopped)
                            })
                        PreviewMode.SPLIT_IMPORT -> PreviewContent.ImportedManifest(SafSplitManifestReader(applicationContext)
                            .readImported(selected,selectedTrail.currentId,entry,snapshot,cancellation))
                        PreviewMode.SPLIT_MANIFEST -> PreviewContent.SplitManifest(SafSplitManifestReader(applicationContext)
                            .read(selected,selectedTrail.currentId,entry,snapshot,cancellation))
                        PreviewMode.HEX -> PreviewContent.Hex(SafBinaryReader(applicationContext)
                            .read(selected,selectedTrail.currentId,entry,snapshot,cancellation))
                        PreviewMode.BINARY_SEARCH -> PreviewContent.ByteSearch(
                            SafScopedReader(applicationContext).read(selected,selectedTrail.currentId,entry,snapshot,cancellation) {
                                open,stopped,size -> BinarySearch.scan(requireNotNull(bytePattern),size,open,stopped)
                            })
                        PreviewMode.FLAC_HEADER -> PreviewContent.Flac(
                            SafScopedReader(applicationContext).read(selected,selectedTrail.currentId,entry,snapshot,cancellation) {
                                open,stopped,size -> FlacStreamInfoPreview.read(open,size,stopped)
                            })
                        PreviewMode.WAVE_HEADER -> PreviewContent.Wave(
                            SafScopedReader(applicationContext).read(selected,selectedTrail.currentId,entry,snapshot,cancellation) {
                                open,stopped,size -> WaveHeaderPreview.read(open,size,stopped)
                            })
                        PreviewMode.SQLITE -> PreviewContent.Sqlite(SafSqliteHeaderReader(applicationContext)
                            .read(selected,selectedTrail.currentId,entry,snapshot,cancellation))
                        PreviewMode.APK -> PreviewContent.Apk(AppZipPreview.readApk(applicationContext,
                            selected,selectedTrail.currentId,entry,snapshot,cancellation))
                        PreviewMode.OFFICE_PACKAGE -> PreviewContent.Office(AppZipPreview.readOffice(applicationContext,
                            selected,selectedTrail.currentId,entry,snapshot,cancellation))
                        PreviewMode.GIT_OBJECT -> PreviewContent.GitObject(
                            SafScopedReader(applicationContext).read(selected,selectedTrail.currentId,entry,snapshot,cancellation) { open,stopped,size ->
                                GitLooseObject.read(requireNotNull(GitLooseObject.expectedId(entry,snapshot,selectedTrail)),size,open,stopped)
                            })
                        PreviewMode.GIT_PACKED_REFS -> PreviewContent.GitPackedRefs(
                            SafScopedReader(applicationContext).read(selected,selectedTrail.currentId,entry,snapshot,cancellation) { open,stopped,size ->
                                GitPackedRefsPreview.read(open,size,stopped)
                            })
                        PreviewMode.GIT_LOOSE_REF -> PreviewContent.GitLooseRef(
                            SafScopedReader(applicationContext).read(selected,selectedTrail.currentId,entry,snapshot,cancellation) { open,stopped,size ->
                                GitHeadPreview.readLooseRef(requireNotNull(GitHeadPreview.looseRefName(entry,snapshot,selectedTrail)),open,size,stopped)
                            })
                        PreviewMode.GIT_HEAD -> PreviewContent.GitHead(SafGitHeadReader(applicationContext)
                            .read(selected,selectedTrail.currentId,entry,snapshot,cancellation))
                        PreviewMode.IMAGE -> PreviewContent.Image(SafImageReader(applicationContext)
                            .readObservation(selected, selectedTrail.currentId, entry, snapshot, cancellation))
                        PreviewMode.AUDIO, PreviewMode.VIDEO -> {
                            val timeline = videoSubtitle?.let { row ->
                                SafSubtitleReader(applicationContext).readTimeline(selected,selectedTrail.currentId,
                                    row,snapshot,cancellation,subtitleEncoding)
                            }
                            val fd = AppAudioPreview.read(applicationContext,
                                selected,selectedTrail.currentId,entry,snapshot,cancellation,video=mode == PreviewMode.VIDEO)
                            try {
                                if (videoSubtitle != null) SafScopedReader(applicationContext).withVerifiedTarget(
                                    selected,selectedTrail.currentId,videoSubtitle,snapshot,cancellation) { _,_ -> Unit }
                                cancellation.throwIfCanceled()
                                PreviewContent.Audio(fd,timeline)
                            } catch (t: Throwable) { runCatching { fd.close() }; throw t }
                        }
                        PreviewMode.EPUB_TEXT -> PreviewContent.EpubText(AppZipPreview.readEpubText(applicationContext,
                            selected,selectedTrail.currentId,entry,snapshot,cancellation,epubChapter,epubApproved))
                        PreviewMode.OFFICE_TEXT -> PreviewContent.OfficeText(AppZipPreview.readOfficeText(applicationContext,
                            selected,selectedTrail.currentId,entry,snapshot,cancellation,officePart,officeApproved))
                        PreviewMode.DOCX_TEXT -> PreviewContent.DocxText(AppZipPreview.readDocxText(applicationContext,
                            selected,selectedTrail.currentId,entry,snapshot,cancellation))
                        PreviewMode.PDF -> PreviewContent.Pdf(AppPdfPreview.read(applicationContext,
                            selected,selectedTrail.currentId,entry,snapshot,cancellation,pdfPage,pdfApproved))
                        PreviewMode.EXTERNAL -> PreviewContent.External(SafExternalViewer(applicationContext)
                            .prepare(selected, selectedTrail.currentId, entry, snapshot, cancellation))
                        PreviewMode.TAR -> PreviewContent.Tar(AppTarArchive.read(applicationContext,
                            selected,selectedTrail.currentId,entry,snapshot,cancellation))
                        PreviewMode.ZIP -> PreviewContent.Zip(AppZipPreview.read(applicationContext,
                            selected, selectedTrail.currentId, entry, snapshot, cancellation))
                        PreviewMode.DRAFT -> PreviewContent.Draft(SafDraftReader(applicationContext)
                            .read(selected, selectedTrail.currentId, entry, snapshot, cancellation))
                    }
                } catch (_: com.decopa.filerion.core.StagedCopy.Cancelled) {
                    failure = R.string.query_cancelled
                    null
                } catch (_: android.os.OperationCanceledException) {
                    failure = R.string.query_cancelled
                    null
                } catch (_: SecurityException) {
                    failure = R.string.access_denied
                    null
                } catch (_: java.io.InterruptedIOException) {
                    failure = R.string.query_cancelled
                    null
                } catch (_: java.io.IOException) {
                    null
                } catch (_: RuntimeException) {
                    null
                }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || tree != selected ||
                        trail !== selectedTrail || result !== snapshot) {
                        if (preview is PreviewContent.Image) preview.value.bitmap.recycle()
                        if (preview is PreviewContent.Pdf) preview.value.bitmap.recycle()
                        if (preview is PreviewContent.Audio) runCatching { preview.value.close() }
                        return@runOnUiThread
                    }
                    loading = false
                    previewLoading = false
                    externalLoading = false
                    signal = null
                    task = null
                    // Revalidate local root, parent and selected target permission
                    // before publishing any result, including external handoff.
                    // For comparisons, include the retained manifest/source and
                    // each explicitly selected part. No provider query on UI.
                    val deliveryEntries = when (mode) {
                        PreviewMode.SPLIT_SET_CHECK -> listOf(entry) + requireNotNull(setCheck).entries
                        PreviewMode.SPLIT_PART_CHECK -> listOf(entry,requireNotNull(partCheck).manifestEntry)
                        PreviewMode.CHECKSUM_MANIFEST_FILE -> listOf(entry,requireNotNull(manifestCheck).source)
                        PreviewMode.VIDEO -> listOfNotNull(entry,videoSubtitle)
                        else -> listOf(entry)
                    }
                    if ((preview == null && failure == R.string.access_denied) ||
                        deliveryEntries.any { !previewGrantsPresent(selected,selectedTrail.currentId,it) }) {
                        if (preview is PreviewContent.Image) preview.value.bitmap.recycle()
                        if (preview is PreviewContent.Pdf) preview.value.bitmap.recycle()
                        if (preview is PreviewContent.Audio) runCatching { preview.value.close() }
                        propertiesDialog?.dismiss()
                        propertiesDialog = null
                        clearDeniedListing()
                        message = R.string.access_denied
                        render()
                        return@runOnUiThread
                    }
                    message = if (preview == null) failure else null
                    // Record only successful local display previews, never operations,
                    // external handoff, drafts or checksum/split comparisons.
                    val recordRecent = when (mode) {
                        PreviewMode.TEXT, PreviewMode.LITERAL_SOURCE, PreviewMode.UTF16_TEXT, PreviewMode.JSON,
                        PreviewMode.CSV, PreviewMode.CSV_SEMICOLON, PreviewMode.SUBTITLE,
                        PreviewMode.SUBTITLE_WINDOWS1254, PreviewMode.HEX, PreviewMode.IMAGE, PreviewMode.PDF,
                        PreviewMode.ZIP, PreviewMode.TAR, PreviewMode.APK, PreviewMode.OFFICE_PACKAGE,
                        PreviewMode.DOCX_TEXT, PreviewMode.OFFICE_TEXT, PreviewMode.EPUB_TEXT,
                        PreviewMode.SQLITE, PreviewMode.GIT_HEAD, PreviewMode.WAVE_HEADER, PreviewMode.FLAC_HEADER -> true
                        else -> false
                    }
                    if (preview != null && recordRecent)
                        recentPreviews.record(tabId,selectedTrail,entry,snapshot)
                    render()
                    when (preview) {
                        is PreviewContent.Text -> showPreview(preview.value,entry,snapshot,tabId,
                            mode == PreviewMode.LITERAL_SOURCE || mode == PreviewMode.UTF16_TEXT,
                            mode == PreviewMode.UTF16_TEXT)
                        is PreviewContent.Subtitle -> showSubtitlePreview(preview.value)
                        is PreviewContent.Csv -> showCsvPreview(preview.value,entry,snapshot,tabId)
                        is PreviewContent.Json -> showJsonPreview(preview.value,entry,snapshot,tabId)
                        is PreviewContent.Hex -> showHexPreview(preview.value,entry,snapshot,tabId)
                        is PreviewContent.ByteSearch -> showBinarySearch(preview.value,entry,snapshot,tab)
                        is PreviewContent.Checksum -> showChecksum(preview.value,entry,snapshot,tabId)
                        is PreviewContent.ManifestFileResult -> showManifestFileResult(preview.outcome,entry,snapshot,tab,requireNotNull(manifestCheck))
                        is PreviewContent.SplitManifest -> showSplitManifest(preview.value,entry,snapshot)
                        is PreviewContent.ImportedManifest -> showImportedManifest(preview.value,entry,snapshot)
                        is PreviewContent.WorkspacePreset -> showImportedWorkspacePreset(preview.value,tab,snapshot)
                        is PreviewContent.ImportedPartResult -> showImportedPartResult(preview.matches,preview.index,entry)
                        is PreviewContent.ImportedSetResult -> showImportedSetResult(preview.matches,entry,
                            snapshot,requireNotNull(setCheck))
                        is PreviewContent.Sqlite -> showSqliteHeader(preview.value)
                        is PreviewContent.Wave -> showWaveHeader(preview.value)
                        is PreviewContent.Flac -> showFlacHeader(preview.value)
                        is PreviewContent.Apk -> showApkLayout(preview.value,entry,snapshot,tabId)
                        is PreviewContent.Office -> showOfficePackage(preview.value,entry,snapshot,tabId)
                        is PreviewContent.GitHead -> showGitHead(preview.value)
                        is PreviewContent.GitLooseRef -> showGitLooseRef(preview.value)
                        is PreviewContent.GitObject -> showGitObject(preview.value)
                        is PreviewContent.GitPackedRefs -> showGitPackedRefs(preview.value)
                        is PreviewContent.Image -> showImagePreview(preview.value,entry.mimeType == "image/jpeg")
                        is PreviewContent.Pdf -> showPdfPreview(preview.value,entry,snapshot,tab)
                        is PreviewContent.DocxText -> showDocxText(preview.value,entry,snapshot,tab)
                        is PreviewContent.EpubText -> showEpubText(preview.value,entry,snapshot,tab)
                        is PreviewContent.OfficeText -> showOfficeText(preview.value,entry,snapshot,tab)
                        is PreviewContent.Audio -> showAudioPreview(preview.value,entry,snapshot,tab,mode == PreviewMode.VIDEO,
                            videoSubtitle,preview.timeline)
                        is PreviewContent.External -> launchExternal(preview.intent)
                        is PreviewContent.Zip -> showZipPreview(preview.value,entry,snapshot,tabId)
                        is PreviewContent.Tar -> showTarPreview(preview.value,entry,snapshot,tab)
                        is PreviewContent.Draft -> showDraft(preview.value, entry, snapshot, tabId)
                        null -> Unit
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            message = unavailable
            render()
        }
    }

    private fun launchExternal(intent: Intent) {
        // This runs only in the current, active epoch after explicit confirmation.
        // The platform owns chooser resolution and temporary grant lifetime.
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.open_external)))
        } catch (_: ActivityNotFoundException) {
            message = R.string.external_unavailable
            render()
        } catch (_: SecurityException) {
            message = R.string.access_denied
            clearDeniedListing()
            render()
        }
    }

    private fun showAudioPreview(source: android.os.ParcelFileDescriptor, entry: DirectoryEntry,
                                 snapshot: DirectoryResult.Entries, tab: ExplorerTab<Uri>, video: Boolean,
                                 subtitle: DirectoryEntry?, timeline: SubtitlePreview.Timeline?) {
        if (!allowScopedSnapshot(tab,snapshot)) { runCatching { source.close() }; return }
        propertiesDialog?.dismiss()
        val player = try {
            ForegroundAudioDialog(this,DisplayLabel.safe(entry.displayName).take(240),video=video,
                protectSurface=!screenCaptureAllowed,timeline=timeline, subtitleName=subtitle?.let { DisplayLabel.safe(it.displayName).take(240) },
                valid = { active && tabs.active === tab && result === snapshot &&
                    tree == tab.root && previewGrantsPresent(tab.root,tab.trail.currentId,entry) &&
                    (subtitle == null || previewGrantsPresent(tab.root,tab.trail.currentId,subtitle)) },
                closed = { dialog -> if (propertiesDialog === dialog) propertiesDialog = null })
        } catch (_: RuntimeException) {
            runCatching { source.close() }
            message = if (video) R.string.video_preview_unavailable else R.string.audio_preview_unavailable
            render()
            return
        }
        propertiesDialog = player.dialog
        player.show(source)
    }

    private fun showEpubText(observed: ArchivePreviewObservation<EpubTextPreview.Chapter>,
                             entry: DirectoryEntry, snapshot: DirectoryResult.Entries, tab: ExplorerTab<Uri>) {
        val value = observed.value
        val notice = getString(R.string.epub_chapter,value.index+1,value.count) + "\n" +
            getString(R.string.epub_text_notice) + if (value.text.truncated)
            "\n" + getString(R.string.docx_text_truncated) else ""
        showIndexedTextPreview(R.string.epub_text_title,notice,
            value.text.text.ifEmpty { getString(R.string.docx_text_empty) },value.text,
            value.index,value.count,entry,snapshot,tab) { index ->
            preview(entry,snapshot,mode=PreviewMode.EPUB_TEXT,epubChapter=index,epubApproved=observed.evidence)
        }
    }

    private fun showOfficeText(observed: ArchivePreviewObservation<OfficePartTextPreview.Part>,
                               entry: DirectoryEntry,snapshot: DirectoryResult.Entries,tab: ExplorerTab<Uri>) {
        val value = observed.value
        val notice = getString(R.string.office_text_part,value.index+1,value.count,value.label) +
            (if (value.hidden) "\n"+getString(R.string.office_text_hidden) else "") + "\n" +
            getString(R.string.office_text_notice) + if (value.text.truncated)
            "\n" + getString(R.string.docx_text_truncated) else ""
        val body = if (!value.available) getString(R.string.office_text_part_unavailable)
            else value.text.text.ifEmpty { getString(R.string.docx_text_empty) }
        showIndexedTextPreview(R.string.office_text_title,notice,body,value.text.takeIf { value.available },
            value.index,value.count,entry,snapshot,tab) { index ->
            preview(entry,snapshot,mode=PreviewMode.OFFICE_TEXT,officePart=index,officeApproved=observed.evidence)
        }
    }

    /** Both readers use declared document order, not archive path order.
     * Selecting an ordinal is local; only an explicit Go action starts a read. */
    private fun showIndexedTextPreview(title: Int,notice: String,body: String,section: TextPreview?,
                                       index: Int,count: Int,
                                       entry: DirectoryEntry,snapshot: DirectoryResult.Entries,
                                       tab: ExplorerTab<Uri>,openPart: (Int) -> Unit) {
        if (count !in 1..128 || index !in 0 until count || !allowScopedEntry(tab,snapshot,entry)) return
        propertiesDialog?.dismiss()
        val chooser = Spinner(this,Spinner.MODE_DROPDOWN).apply {
            isSaveEnabled = false
            contentDescription = getString(R.string.document_part_select)
            adapter = ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_item,
                (1..count).map { getString(R.string.document_part_number,it) }).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            setSelection(index)
        }
        val go = Button(this).apply {
            setText(R.string.document_part_go)
            isSaveEnabled = false
        }
        val status = TextView(this).apply {
            isSaveEnabled = false
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val input = EditText(this).apply {
            hint = getString(R.string.preview_find_input)
            contentDescription = hint
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = true
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters = arrayOf(InputFilter { _,start,end,dest,dstart,dend ->
                EntryView.overflowReplacement(dest.length-(dend-dstart),end-start)
            })
        }
        val find = Button(this).apply { setText(R.string.preview_find); isSaveEnabled = false }
        val findStatus = TextView(this).apply {
            isSaveEnabled = false
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val shown = TextView(this).apply {
            autoLinkMask = 0
            linksClickable = false
            text = body
            isSaveEnabled = false
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16),dp(12),dp(16),dp(12))
            addView(TextView(this@MainActivity).apply {
                text = notice
                isSaveEnabled = false
            })
            if (count > 1) {
                addView(chooser)
                addView(go)
                addView(status)
            }
            if (section != null && section.text.isNotEmpty()) {
                addView(TextView(this@MainActivity).apply { setText(R.string.preview_find_notice) })
                addView(input)
                addView(find)
                addView(findStatus)
            }
            addView(shown)
        }
        val dialog = AlertDialog.Builder(this).setTitle(title)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(android.R.string.ok,null)
            .apply {
                if (count > 1) {
                    setNegativeButton(R.string.pdf_previous,null)
                    setNeutralButton(R.string.pdf_next,null)
                }
            }.create()
        propertiesDialog = dialog
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?,start: Int,count: Int,after: Int) = Unit
            override fun onTextChanged(s: CharSequence?,start: Int,before: Int,count: Int) {
                findStatus.text = ""
                shown.text = body
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        find.setOnClickListener {
            if (section == null || propertiesDialog !== dialog || !dialog.isShowing ||
                !allowScopedEntry(tab,snapshot,entry)) return@setOnClickListener
            val found = PreviewFind.findSection(section,input.text.toString())
            if (found == null) {
                findStatus.setText(R.string.preview_find_invalid)
                shown.text = body
                return@setOnClickListener
            }
            findStatus.text = getString(if (found.partial) R.string.preview_find_partial
                else R.string.preview_find_count,found.count,found.highlights.size)
            if (found.highlights.isEmpty()) shown.text = body
            else {
                val marked = android.text.SpannableString(section.text)
                for (hit in found.highlights) {
                    marked.setSpan(android.text.style.BackgroundColorSpan(accent),hit.start,hit.end,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    marked.setSpan(android.text.style.ForegroundColorSpan(backgroundColor),hit.start,hit.end,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    marked.setSpan(android.text.style.StyleSpan(Typeface.BOLD),hit.start,hit.end,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                shown.text = marked
            }
        }
        dialog.setOnDismissListener {
            input.text?.clear()
            findStatus.text = ""
            shown.text = ""
            if (propertiesDialog === dialog) propertiesDialog = null
        }
        dialog.show()
        if (count == 1) return
        fun navigate(target: Int) {
            if (target !in 0 until count || propertiesDialog !== dialog || !dialog.isShowing ||
                !allowScopedEntry(tab,snapshot,entry)) return
            if (target == index) {
                status.setText(R.string.document_part_current)
                return
            }
            dialog.dismiss()
            openPart(target)
        }
        chooser.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?,view: View?,position: Int,id: Long) {
                status.text = ""
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {
                status.text = ""
            }
        }
        go.setOnClickListener { navigate(chooser.selectedItemPosition) }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
            isEnabled = index > 0
            setOnClickListener { navigate(index-1) }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.apply {
            isEnabled = index+1 < count
            setOnClickListener { navigate(index+1) }
        }
    }

    private fun showDocxText(value: TextPreview,entry: DirectoryEntry,
                             snapshot: DirectoryResult.Entries,tab: ExplorerTab<Uri>) {
        val notice = getString(R.string.docx_text_notice) + if (value.truncated)
            "\n\n" + getString(R.string.docx_text_truncated) else ""
        showIndexedTextPreview(R.string.docx_text_title,notice,
            value.text.ifEmpty { getString(R.string.docx_text_empty) },value,
            0,1,entry,snapshot,tab) { /* Single displayed body; no navigation. */ }
    }

    private fun showJsonPreview(value: JsonPreview.Observation, entry: DirectoryEntry, snapshot: DirectoryResult.Entries, tabId: Long) {
        val tab = tabs.active?.takeIf { it.id == tabId } ?: return
        if (!allowScopedEntry(tab,snapshot,entry)) return
        propertiesDialog?.dismiss()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16),dp(12),dp(16),dp(12))
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.json_preview_notice,value.values) + "\n\n" +
                    getString(R.string.structured_preview_digest,value.sourceSha256)
                isSaveEnabled = false
            })
            addView(TextView(this@MainActivity).apply {
                autoLinkMask = 0
                linksClickable = false
                typeface = android.graphics.Typeface.MONOSPACE
                text = value.text
                isSaveEnabled = false
            })
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.json_preview_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setNeutralButton(R.string.checksum_compare,null)
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        bindPreviewDigestComparison(dialog,tab,snapshot,entry,value.sourceSha256)
    }

    private fun showCsvPreview(value: CsvPreview.Observation, entry: DirectoryEntry, snapshot: DirectoryResult.Entries, tabId: Long) {
        val tab = tabs.active?.takeIf { it.id == tabId } ?: return
        if (!allowScopedEntry(tab,snapshot,entry)) return
        propertiesDialog?.dismiss()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16),dp(12),dp(16),dp(12))
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.csv_preview_notice,value.rows.size,value.columns,
                    value.separator.character.toString()) + "\n\n" +
                    getString(R.string.structured_preview_digest,value.sourceSha256)
                isSaveEnabled = false
            })
            addView(TextView(this@MainActivity).apply {
                autoLinkMask = 0
                linksClickable = false
                text = value.rows.mapIndexed { index, row ->
                    (index+1).toString()+": " + row.joinToString(" | ") { CsvPreview.displayCell(it) }
                }.joinToString("\n\n")
                isSaveEnabled = false
            })
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.csv_preview_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setNeutralButton(R.string.checksum_compare,null)
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        bindPreviewDigestComparison(dialog,tab,snapshot,entry,value.sourceSha256)
    }

    private fun showSubtitlePreview(value: SubtitlePreview.Observation) {
        propertiesDialog?.dismiss()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16),dp(12),dp(16),dp(12))
            addView(TextView(this@MainActivity).apply {
                val encodingLabel = when (value.encoding) {
                    SubtitlePreview.Encoding.UTF8 -> "UTF-8"
                    SubtitlePreview.Encoding.WINDOWS1254 -> "Windows-1254"
                }
                text = getString(R.string.subtitle_preview_notice,value.cues,encodingLabel) + "\n\n" +
                    getString(if (value.prefixOnly) R.string.subtitle_preview_prefix else R.string.subtitle_preview_complete)
                isSaveEnabled = false
            })
            addView(TextView(this@MainActivity).apply {
                autoLinkMask = 0
                linksClickable = false
                text = value.text
                isSaveEnabled = false
            })
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.subtitle_preview_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun showGitObject(observation: GitLooseObject.Observation) {
        propertiesDialog?.dismiss()
        val description = getString(R.string.git_object_result,observation.type,observation.bytes,
            if (observation.objectId.length == 40) "SHA-1" else "SHA-256",observation.objectId)
        val links = observation.commitLinks
        val entries = observation.treeEntries
        val detail = when (observation.type) {
            "commit" -> if (links == null) "\n\n"+getString(R.string.git_commit_links_unavailable)
                else "\n\n"+getString(R.string.git_commit_links,links.tree,links.parents.size)+
                    links.parents.joinToString("") { "\n"+it }
            "tree" -> if (entries == null) "\n\n"+getString(R.string.git_tree_unavailable)
                else "\n\n"+getString(R.string.git_tree_entries,entries.size)+
                    entries.joinToString("") { row ->
                        val mode = getString(when (row.mode) {
                            "40000" -> R.string.git_tree_directory
                            "100644" -> R.string.git_tree_file
                            "100755" -> R.string.git_tree_executable
                            "120000" -> R.string.git_tree_symlink
                            else -> R.string.git_tree_gitlink
                        })
                        "\n\n"+mode+": "+DisplayLabel.safe(row.name)+"\n"+row.objectId
                    }
            "blob" -> observation.blobText?.let {
                "\n\n"+getString(R.string.git_blob_text)+"\n\n"+
                    it.ifEmpty { getString(R.string.git_blob_empty) }
            } ?: "\n\n"+getString(R.string.git_blob_unavailable)
            else -> ""
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.git_object_title)
            .setMessage(description+detail)
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun showGitPackedRefs(observation: GitPackedRefsPreview.Observation) {
        propertiesDialog?.dismiss()
        val description = getString(R.string.git_packed_refs_notice,observation.refs.size)
        val rows = observation.refs.joinToString("") { row ->
            "\n\n"+row.name+"\n"+row.objectId+
                (row.peeledId?.let { "\n"+getString(R.string.git_packed_refs_peeled,it) } ?: "")
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.git_packed_refs_title)
            .setMessage(description+rows).setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun showGitLooseRef(reference: GitHeadPreview.LooseRef) {
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.git_loose_ref_title)
            .setMessage(getString(R.string.git_loose_ref_result,reference.name,reference.objectId))
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun showGitHead(head: GitHeadPreview.Head) {
        val label = if (head.kind == GitHeadPreview.Kind.BRANCH_REFERENCE)
            R.string.git_head_branch else R.string.git_head_detached
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.git_head_title)
            .setMessage(getString(label,head.value)+"\n\n"+getString(R.string.git_head_notice))
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun showOfficePackage(observed: ArchivePreviewObservation<OfficePackagePreview.Layout>,
                                entry: DirectoryEntry, snapshot: DirectoryResult.Entries, tabId: Long) {
        val tab = tabs.active?.takeIf { it.id == tabId } ?: return
        if (!allowScopedEntry(tab,snapshot,entry)) return
        val layout = observed.value
        val lines = listOf(
            getString(R.string.office_package_notice,layout.kind.name),
            getString(R.string.office_package_counts,layout.members,layout.fileMembers,layout.relationshipParts),
            getString(R.string.office_package_named_parts,layout.mediaParts,layout.embeddingParts,layout.namedVbaParts)
        )
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.office_package_title)
            .setMessage((lines + getString(R.string.structured_preview_digest,observed.evidence.sha256)).joinToString("\n\n"))
            .setNeutralButton(R.string.checksum_compare,null)
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        bindPreviewDigestComparison(dialog,tab,snapshot,entry,observed.evidence.sha256)
    }

    private fun showApkLayout(observed: ArchivePreviewObservation<ApkLayout>,
                                entry: DirectoryEntry, snapshot: DirectoryResult.Entries, tabId: Long) {
        val tab = tabs.active?.takeIf { it.id == tabId } ?: return
        if (!allowScopedEntry(tab,snapshot,entry)) return
        val layout = observed.value
        val lines = listOf(
            getString(R.string.apk_layout_notice),
            getString(R.string.apk_layout_counts,layout.entries,layout.dexEntries),
            getString(if (layout.resourceTable) R.string.apk_layout_resources_present
                else R.string.apk_layout_resources_absent),
            getString(R.string.apk_layout_native,layout.nativeLibraries,
                layout.knownAbis.joinToString(", ").ifEmpty { getString(R.string.metadata_unknown) },
                layout.otherAbiLibraries),
            getString(R.string.apk_layout_legacy,layout.legacySignatureFiles)
        )
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.apk_layout_title)
            .setMessage((lines + getString(R.string.structured_preview_digest,observed.evidence.sha256)).joinToString("\n\n"))
            .setNeutralButton(R.string.checksum_compare,null)
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        bindPreviewDigestComparison(dialog,tab,snapshot,entry,observed.evidence.sha256)
    }

    private fun showFlacHeader(header: FlacStreamInfoPreview.Header) {
        val unknown = getString(R.string.metadata_unknown)
        val lines = listOf(
            getString(R.string.flac_header_notice),
            getString(R.string.flac_header_format,header.channels,header.sampleRate,header.bits),
            getString(R.string.flac_header_samples,header.declaredSamples?.toString() ?: unknown),
            getString(R.string.flac_header_duration,header.declaredDurationMillis?.toString() ?: unknown),
            getString(R.string.flac_header_block,header.minBlock,header.maxBlock),
            getString(R.string.flac_header_frame,header.minFrame?.toString() ?: unknown,
                header.maxFrame?.toString() ?: unknown)
        )
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.flac_header_title)
            .setMessage(lines.joinToString("\n\n"))
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun showWaveHeader(header: WaveHeaderPreview.Header) {
        val lines = listOf(
            getString(R.string.wave_header_notice),
            getString(R.string.wave_header_format,header.channels,header.sampleRate,header.bits,header.validBits),
            getString(R.string.wave_header_mask,header.channelMask?.takeUnless { it == 0L }?.let {
                "0x"+java.lang.Long.toHexString(it).uppercase(java.util.Locale.ROOT)
            } ?: getString(R.string.metadata_unknown)),
            getString(R.string.wave_header_declared,header.dataBytes,header.declaredFrames,header.declaredContainerBytes),
            getString(R.string.wave_header_duration,header.declaredDurationMillis)
        )
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.wave_header_title)
            .setMessage(lines.joinToString("\n\n"))
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun showSqliteHeader(header: SqliteHeader) {
        val unknown = getString(R.string.metadata_unknown)
        val encoding = when (header.encoding) {
            1 -> "UTF-8"
            2 -> "UTF-16LE"
            3 -> "UTF-16BE"
            else -> unknown
        }
        val format = if (header.readVersion == 2 || header.writeVersion == 2)
            R.string.sqlite_header_wal else R.string.sqlite_header_rollback
        val lines = listOf(
            getString(R.string.sqlite_header_notice),
            getString(R.string.sqlite_header_page,header.pageBytes,header.reservedBytes),
            getString(format,header.readVersion,header.writeVersion),
            getString(R.string.sqlite_header_pages,header.headerPages?.toString() ?: unknown),
            getString(R.string.sqlite_header_schema,header.schemaFormat.toString().takeUnless { it == "0" } ?: unknown),
            getString(R.string.sqlite_header_encoding,encoding),
            getString(R.string.sqlite_header_user,header.userVersion),
            getString(R.string.sqlite_header_app,header.applicationId),
            getString(R.string.sqlite_header_writer,header.writerVersion)
        )
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.sqlite_header_title)
            .setMessage(lines.joinToString("\n\n"))
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun showHexPreview(preview: HexPreview, entry: DirectoryEntry, snapshot: DirectoryResult.Entries, tabId: Long) {
        val tab = tabs.active?.takeIf { it.id == tabId } ?: return
        if (!allowScopedEntry(tab,snapshot,entry)) return
        val sourceDigest = preview.sourceSha256.takeUnless { preview.truncated }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad,pad,pad,pad)
            addView(TextView(this@MainActivity).apply {
                text = getString(if (preview.truncated) R.string.hex_preview_truncated
                    else R.string.hex_preview_notice,preview.bytes)
                isSaveEnabled = false
            })
            addView(TextView(this@MainActivity).apply {
                text = if (sourceDigest != null)
                    getString(R.string.structured_preview_digest,sourceDigest)
                else getString(R.string.preview_digest_unavailable)
                isSaveEnabled = false
            })
            addView(android.widget.HorizontalScrollView(this@MainActivity).apply {
                addView(TextView(this@MainActivity).apply {
                    text = preview.text.ifEmpty { getString(R.string.preview_empty) }
                    typeface = Typeface.MONOSPACE
                    textSize = 12f
                    isSaveEnabled = false
                })
            })
        }
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.hex_preview_title)
            .setView(ScrollView(this).apply { addView(body) })
            .apply { if (sourceDigest != null) setNeutralButton(R.string.checksum_compare,null) }
            .setNegativeButton(R.string.binary_search_title,null)
            .setPositiveButton(android.R.string.ok,null)
            .create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
            if (propertiesDialog !== dialog || !dialog.isShowing || !allowScopedEntry(tab,snapshot,entry))
                return@setOnClickListener
            dialog.dismiss()
            promptBinarySearch(entry,snapshot,tab)
        }
        if (sourceDigest != null) bindPreviewDigestComparison(dialog,tab,snapshot,entry,sourceDigest)
    }

    private fun promptBinarySearch(entry: DirectoryEntry,snapshot: DirectoryResult.Entries,
                                   tab: ExplorerTab<Uri>) {
        if (!allowScopedEntry(tab,snapshot,entry)) return
        val input = EditText(this).apply {
            hint = getString(R.string.binary_search_hint)
            contentDescription = hint
            isSingleLine = true
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters = arrayOf(InputFilter { _,start,end,dest,dstart,dend ->
                EntryView.overflowReplacement(dest.length-(dend-dstart),end-start)
            })
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16),dp(8),dp(16),dp(8))
            addView(TextView(this@MainActivity).apply { setText(R.string.binary_search_notice) })
            addView(input)
        }
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.binary_search_title)
            .setView(content).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.search_go,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener {
            input.text?.clear()
            if (propertiesDialog === dialog) propertiesDialog = null
        }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            val pattern = input.text.toString()
            if (!BinarySearch.validPattern(pattern)) {
                input.error = getString(R.string.binary_search_invalid)
                return@setOnClickListener
            }
            if (propertiesDialog !== dialog || !dialog.isShowing || !allowScopedEntry(tab,snapshot,entry))
                return@setOnClickListener
            dialog.dismiss()
            preview(entry,snapshot,mode=PreviewMode.BINARY_SEARCH,bytePattern=pattern)
        }
    }

    private fun showBinarySearch(value: BinarySearch.Result,entry: DirectoryEntry,
                                 snapshot: DirectoryResult.Entries,tab: ExplorerTab<Uri>) {
        if (!allowScopedEntry(tab,snapshot,entry)) return
        val description = getString(if (value.partial) R.string.binary_search_partial
            else R.string.binary_search_complete,value.bytes,value.count,value.offsets.size)
        val offsets = value.offsets.joinToString("\n") { "0x"+it.toString(16).uppercase(java.util.Locale.ROOT) }
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.binary_search_title)
            .setMessage(description + if (offsets.isNotEmpty()) "\n\n"+offsets else "")
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun showPreview(preview: TextPreview, entry: DirectoryEntry, snapshot: DirectoryResult.Entries, tabId: Long,
                            literalSource: Boolean, utf16: Boolean = false) {
        val tab = tabs.active?.takeIf { it.id == tabId } ?: return
        if (!allowScopedEntry(tab,snapshot,entry)) return
        propertiesDialog?.dismiss()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
        }
        val notice = getString(if (preview.truncated) R.string.preview_truncated else R.string.preview_notice)
        content.addView(TextView(this).apply { text = notice })
        if (literalSource) content.addView(TextView(this).apply { setText(R.string.literal_source_preview_notice) })
        if (utf16) content.addView(TextView(this).apply { setText(R.string.utf16_preview_notice) })
        val sourceDigest = preview.sourceSha256
        content.addView(TextView(this).apply {
            text = if (!preview.truncated && sourceDigest != null)
                getString(R.string.structured_preview_digest,sourceDigest)
            else getString(R.string.preview_digest_unavailable)
            isSaveEnabled = false
        })
        content.addView(TextView(this).apply { setText(R.string.preview_find_notice) })
        val input = EditText(this).apply {
            hint = getString(R.string.preview_find_input)
            contentDescription = getString(R.string.preview_find_input)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = true
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters = arrayOf(InputFilter { _,start,end,dest,dstart,dend ->
                EntryView.overflowReplacement(dest.length-(dend-dstart),end-start)
            })
        }
        val status = TextView(this).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        val shown = TextView(this).apply {
            autoLinkMask = 0
            linksClickable = false
            isSaveEnabled = false
            if (literalSource) typeface = android.graphics.Typeface.MONOSPACE
            text = preview.text.ifEmpty { getString(R.string.preview_empty) }
        }
        val find = Button(this).apply { setText(R.string.preview_find) }
        content.addView(input)
        content.addView(find)
        content.addView(status)
        content.addView(shown)
        val dialog = AlertDialog.Builder(this)
            .setTitle(when {
                utf16 -> R.string.utf16_preview_title
                literalSource -> R.string.literal_source_preview_title
                else -> R.string.preview_text
            })
            .setView(ScrollView(this).apply { addView(content) })
            .apply {
                if (!preview.truncated && sourceDigest != null)
                    setNeutralButton(R.string.checksum_compare,null)
            }
            .setPositiveButton(android.R.string.ok, null)
            .create()
        propertiesDialog = dialog
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                status.text = ""
                shown.text = preview.text.ifEmpty { getString(R.string.preview_empty) }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        find.setOnClickListener {
            if (propertiesDialog !== dialog || !dialog.isShowing ||
                !allowScopedEntry(tab,snapshot,entry)) return@setOnClickListener
            val found = PreviewFind.find(preview,input.text.toString())
            if (found == null) {
                status.setText(R.string.preview_find_invalid)
                shown.text = preview.text.ifEmpty { getString(R.string.preview_empty) }
                return@setOnClickListener
            }
            status.text = getString(if (found.partial) R.string.preview_find_partial else R.string.preview_find_count,
                found.count,found.highlights.size)
            if (found.highlights.isEmpty()) {
                shown.text = preview.text.ifEmpty { getString(R.string.preview_empty) }
            } else {
                val marked = android.text.SpannableString(preview.text)
                for (hit in found.highlights) {
                    marked.setSpan(android.text.style.BackgroundColorSpan(accent),hit.start,hit.end,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    marked.setSpan(android.text.style.ForegroundColorSpan(backgroundColor),hit.start,hit.end,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    marked.setSpan(android.text.style.StyleSpan(Typeface.BOLD),hit.start,hit.end,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                shown.text = marked
            }
        }
        dialog.setOnDismissListener {
            input.text?.clear()
            shown.text = ""
            status.text = ""
            if (propertiesDialog === dialog) propertiesDialog = null
        }
        dialog.show()
        if (!preview.truncated && sourceDigest != null)
            bindPreviewDigestComparison(dialog,tab,snapshot,entry,sourceDigest)
    }

    /** The comparison consumes this exact foreground dialog and retains only
     * its already observed digest. It never reopens the provider. */
    private fun bindPreviewDigestComparison(dialog: AlertDialog, tab: ExplorerTab<Uri>,
                                            snapshot: DirectoryResult.Entries, entry: DirectoryEntry, digest: String) {
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            if (propertiesDialog !== dialog || !dialog.isShowing ||
                !allowScopedEntry(tab,snapshot,entry)) return@setOnClickListener
            dialog.dismiss()
            showPreviewDigestComparison(tab,snapshot,entry,digest)
        }
    }

    private fun showPreviewDigestComparison(tab: ExplorerTab<Uri>,
                                            snapshot: DirectoryResult.Entries, entry: DirectoryEntry, digest: String) {
        if (!allowScopedEntry(tab,snapshot,entry)) return
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.structured_preview_digest,digest)
                isSaveEnabled = false
            })
            addView(TextView(this@MainActivity).apply {
                setText(R.string.preview_digest_compare_notice)
            })
        }
        val expected = EditText(this).apply {
            hint = getString(R.string.checksum_expected)
            contentDescription = getString(R.string.checksum_expected)
            isSingleLine = true
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            textDirection = View.TEXT_DIRECTION_LTR
            filters = arrayOf(InputFilter { _,start,end,dest,dstart,dend ->
                FileChecksum.overflowReplacement(dest.length-(dend-dstart),end-start)
            })
        }
        val status = TextView(this).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            isSaveEnabled = false
        }
        val check = Button(this).apply { setText(R.string.checksum_compare) }
        content.addView(expected)
        content.addView(check)
        content.addView(status)
        val dialog = AlertDialog.Builder(this).setTitle(R.string.checksum_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        expected.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { status.text = "" }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        check.setOnClickListener {
            if (propertiesDialog !== dialog || !dialog.isShowing ||
                !allowScopedEntry(tab,snapshot,entry)) return@setOnClickListener
            status.setText(when (FileChecksum.matchesDigest(digest,expected.text.toString())) {
                true -> R.string.checksum_match
                false -> R.string.checksum_mismatch
                null -> R.string.checksum_invalid
            })
        }
        dialog.setOnDismissListener {
            expected.text?.clear()
            status.text = ""
            if (propertiesDialog === dialog) propertiesDialog = null
        }
        dialog.show()
    }

    private fun prepareDraftExport(payload: DraftExport, snapshot: DirectoryResult.Entries, tabId: Long,
                                   onPreparationFailed: () -> Unit) {
        val tab = tabs.active?.takeIf { it.id == tabId } ?: return
        if (!allowScopedSnapshot(tab,snapshot)) return
        val selected = tab.root
        val authority = selected.authority ?: return
        val selectedTrail = tab.trail
        propertiesDialog?.dismiss()
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportLoading = true
        exportNotice = null
        message = null
        render()
        try {
            task = worker.submit {
                var denied = false
                val prepared = try {
                    cancellation.throwIfCanceled()
                    if (!isGrantedTree(selected)) throw SecurityException("Draft scope denied")
                    val stager = AppCopyWorkspace.get(applicationContext)
                    val receipt = stager.stage(UUID.randomUUID(), payload::open,
                        TextDraftPolicy.MAX_BYTES.toLong(), payload.bytes) { cancellation.isCanceled }
                    cancellation.throwIfCanceled()
                    if (!isGrantedTree(selected)) throw SecurityException("Draft scope denied")
                    val request = SafNewDocumentExporter(applicationContext, stager)
                        .createIntent(payload.name, payload.mime)
                    val sourceEntry = snapshot.entries.singleOrNull { it.documentId == payload.sourceId }
                        ?: throw java.io.IOException("Draft source no longer uniquely observed")
                    PendingExport(receipt, authority, payload.sourceId, payload.mime,
                        sourceScope=ExportSourceScope.capture(selected,selectedTrail.currentId,listOf(sourceEntry),snapshot)) to request
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab ||
                        tree != selected || trail !== selectedTrail || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportLoading = false
                    if (denied || !isGrantedTree(selected)) {
                        // As with a copied source, an already verified private
                        // stage remains subject to the explicit recovery flow.
                        clearDeniedListing()
                        message = R.string.access_denied
                        exportNotice = R.string.export_interrupted
                        render()
                    } else if (prepared == null) {
                        exportNotice = R.string.export_failed
                        render()
                        onPreparationFailed()
                    } else launchExportPicker(prepared.first, prepared.second)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.export_failed
            render()
            if (allowScopedSnapshot(tab,snapshot)) onPreparationFailed()
        }
    }

    private fun showImportedManifest(manifest: SplitMerge.Manifest, manifestEntry: DirectoryEntry,
                                     snapshot: DirectoryResult.Entries) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot) || !SplitManifestImport.eligible(manifestEntry,snapshot)) return
        val selectedTrail = trail
        propertiesDialog?.dismiss()
        val parts = manifest.parts
        // Show bounded labels; do not let visually identical choices identify different objects.
        fun label(entry: DirectoryEntry): String {
            val raw = DisplayLabel.safe(entry.displayName)
            val cut = if (raw.length > 240 && Character.isHighSurrogate(raw[239])) 239 else 240
            return if (raw.length > 240) raw.take(cut) + "…" else raw
        }
        val filePrompt = getString(R.string.split_verify_file)
        val admitted = SplitManifestImport.candidateRows(manifestEntry,snapshot,manifest)
        // Label collisions must include all listed rows, even ineligible choices.
        val labels = java.util.IdentityHashMap<DirectoryEntry,String>(snapshot.entries.size)
        val labelCounts = HashMap<String,Int>()
        if (admitted.isNotEmpty()) for (entry in snapshot.entries) {
            val name = label(entry)
            labels[entry] = name
            labelCounts[name] = (labelCounts[name] ?: 0)+1
        }
        val candidates = admitted.map { it to labels.getValue(it) }.filter { (_, name) ->
            name.isNotBlank() && name != filePrompt && labelCounts[name] == 1
        }
        fun chooser(labels: List<String>, description: Int) = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_item,labels).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            contentDescription = getString(description)
            isSaveEnabled = false
        }
        val partPicker = chooser(listOf(getString(R.string.split_part_choose)) +
            parts.map { getString(R.string.split_part_label,it.index+1,it.bytes) },R.string.split_part_choose)
        val filePicker = chooser(listOf(filePrompt) +
            candidates.map { it.second },R.string.split_verify_file)
        val compare = Button(this).apply {
            text = getString(R.string.split_verify_action)
            isEnabled = candidates.isNotEmpty()
        }
        val status = TextView(this).apply {
            isSaveEnabled = false
            text = getString(if (candidates.isEmpty()) R.string.split_verify_no_candidates else R.string.split_verify_notice)
        }
        val assign = Button(this).apply {
            text = getString(R.string.split_set_assign)
            isEnabled = candidates.size >= parts.size
        }
        val verifySet = Button(this).apply {
            text = getString(R.string.split_set_action)
            isEnabled = false
        }
        val mergeSet = Button(this).apply {
            text = getString(R.string.split_merge_save)
            isEnabled = false
        }
        val clearAssignments = Button(this).apply {
            text = getString(R.string.split_set_clear)
            isEnabled = false
        }
        val assignments = arrayOfNulls<DirectoryEntry>(parts.size)
        val namesById = candidates.associate { it.first.documentId to it.second }
        val mapping = TextView(this).apply {
            isSaveEnabled = false
            text = getString(R.string.split_set_progress,0,parts.size)
        }
        fun renderAssignments() {
            val selectedRows = assignments.filterNotNull()
            mapping.text = (listOf(getString(R.string.split_set_progress,selectedRows.size,parts.size)) +
                assignments.mapIndexedNotNull { i,row ->
                    row?.let { getString(R.string.split_set_mapping,i+1,namesById.getValue(it.documentId)) }
                }).joinToString("\n")
            val complete = SplitManifestImport.setEligible(manifestEntry,selectedRows,snapshot,manifest)
            verifySet.isEnabled = complete
            mergeSet.isEnabled = complete
            clearAssignments.isEnabled = selectedRows.isNotEmpty()
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.split_import_notice,parts.size,manifest.bytes,manifest.partBytes)
                isSaveEnabled = false
            })
            addView(status)
            addView(partPicker)
            addView(filePicker)
            addView(compare)
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.split_set_notice)
                isSaveEnabled = false
            })
            addView(assign)
            addView(mapping)
            addView(clearAssignments)
            addView(verifySet)
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.split_merge_notice)
                isSaveEnabled = false
            })
            addView(mergeSet)
            addView(TextView(this@MainActivity).apply {
                text = SplitMerge.encode(manifest)
                typeface = Typeface.MONOSPACE
                textDirection = View.TEXT_DIRECTION_LTR
                isSaveEnabled = false
            })
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.split_import_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        compare.setOnClickListener {
            if (!dialog.isShowing || propertiesDialog !== dialog || trail !== selectedTrail ||
                !allowScopedSnapshot(tab,snapshot)) return@setOnClickListener
            val part = parts.getOrNull(partPicker.selectedItemPosition-1)
            val candidate = candidates.getOrNull(filePicker.selectedItemPosition-1)?.first
            if (part == null || candidate == null ||
                !SplitManifestImport.partEligible(manifestEntry,candidate,snapshot,part)) {
                status.text = getString(R.string.split_verify_selection)
                return@setOnClickListener
            }
            dialog.dismiss()
            preview(candidate,snapshot,PreviewMode.SPLIT_PART_CHECK,
                ImportedPartCheck(manifestEntry,manifest,part.index))
        }
        assign.setOnClickListener {
            if (!dialog.isShowing || propertiesDialog !== dialog || trail !== selectedTrail ||
                !allowScopedSnapshot(tab,snapshot)) return@setOnClickListener
            val part = parts.getOrNull(partPicker.selectedItemPosition-1)
            val candidate = candidates.getOrNull(filePicker.selectedItemPosition-1)?.first
            if (part == null || candidate == null ||
                !SplitManifestImport.partEligible(manifestEntry,candidate,snapshot,part)) {
                status.text = getString(R.string.split_verify_selection)
                return@setOnClickListener
            }
            if (assignments.indices.any { it != part.index && assignments[it]?.documentId == candidate.documentId }) {
                status.text = getString(R.string.split_set_duplicate)
                return@setOnClickListener
            }
            assignments[part.index] = candidate
            renderAssignments()
            status.text = getString(R.string.split_set_notice)
            partPicker.setSelection(0)
            filePicker.setSelection(0)
        }
        clearAssignments.setOnClickListener {
            if (!dialog.isShowing || propertiesDialog !== dialog || trail !== selectedTrail ||
                !allowScopedSnapshot(tab,snapshot)) return@setOnClickListener
            assignments.fill(null)
            renderAssignments()
            status.text = getString(R.string.split_set_notice)
            partPicker.setSelection(0)
            filePicker.setSelection(0)
        }
        verifySet.setOnClickListener {
            if (!dialog.isShowing || propertiesDialog !== dialog || trail !== selectedTrail ||
                !allowScopedSnapshot(tab,snapshot)) return@setOnClickListener
            val selectedRows = assignments.filterNotNull()
            if (!SplitManifestImport.setEligible(manifestEntry,selectedRows,snapshot,manifest)) return@setOnClickListener
            dialog.dismiss()
            preview(manifestEntry,snapshot,PreviewMode.SPLIT_SET_CHECK,
                setCheck=ImportedSetCheck(manifest,selectedRows))
        }
        mergeSet.setOnClickListener {
            if (!dialog.isShowing || propertiesDialog !== dialog || trail !== selectedTrail ||
                !allowScopedSnapshot(tab,snapshot)) return@setOnClickListener
            val selectedRows = assignments.filterNotNull()
            if (!SplitManifestImport.setEligible(manifestEntry,selectedRows,snapshot,manifest)) return@setOnClickListener
            dialog.dismiss()
            prepareImportedMerge(manifestEntry,selectedRows,snapshot,tab,manifest)
        }
        dialog.show()
    }

    private fun prepareImportedMerge(manifestEntry: DirectoryEntry, entries: List<DirectoryEntry>,
                                     snapshot: DirectoryResult.Entries, tab: ExplorerTab<Uri>,
                                     manifest: SplitMerge.Manifest) {
        if (!allowScopedSnapshot(tab,snapshot) ||
            !SplitManifestImport.setEligible(manifestEntry,entries,snapshot,manifest)) return
        val selected = tab.root
        val selectedTrail = tab.trail
        val ordered = entries.toList()
        val mime = "application/octet-stream"
        // Do not disclose a content fingerprint through the suggested filename.
        // The user can choose the actual name in the system document picker.
        val name = "merged.bin"
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportLoading = true
        exportNotice = null
        message = null
        render()
        val observer = transferObserver(token)
        try {
            task = worker.submit {
                var denied = false
                val prepared = try {
                    val reader = SafSplitManifestReader(applicationContext)
                    val sources = reader.mergeSources(selected,manifestEntry,ordered)
                    val stager = AppCopyWorkspace.get(applicationContext)
                    val receipt = reader.stageImportedSet(selected,selectedTrail.currentId,manifestEntry,
                        ordered,snapshot,cancellation,manifest,stager,UUID.randomUUID(),observer)
                    cancellation.throwIfCanceled()
                    if (stager.checkpoint(receipt.operationId)?.mergeSourcesSha256 != sources.commitment)
                        throw java.io.IOException("Merge source binding mismatch")
                    val request = SafNewDocumentExporter(applicationContext,stager).createIntent(name,mime)
                    PendingExport(receipt,null,null,mime,sources,selected,
                        ExportSourceScope.capture(selected,selectedTrail.currentId,listOf(manifestEntry)+ordered,snapshot)) to request
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || tree != selected ||
                        trail !== selectedTrail || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportLoading = false
                    if (denied || !isGrantedTree(selected)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        exportNotice = R.string.export_interrupted
                        render()
                    } else if (prepared == null) {
                        exportNotice = R.string.export_failed
                        render()
                    } else launchExportPicker(prepared.first,prepared.second)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.export_failed
            render()
        }
    }

    private fun showImportedSetResult(matches: Boolean, manifestEntry: DirectoryEntry,
                                      snapshot: DirectoryResult.Entries, check: ImportedSetCheck) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot) ||
            !SplitManifestImport.setEligible(manifestEntry,check.entries,snapshot,check.manifest)) return
        val selectedTrail = trail
        val ordered = check.entries.toList()
        propertiesDialog?.dismiss()
        val message = getString(if (matches) R.string.split_set_match else R.string.split_set_mismatch,
            ordered.size,check.manifest.bytes)
        val builder = AlertDialog.Builder(this).setTitle(R.string.split_set_action)
            .setMessage(if (matches) message+"\n\n"+getString(R.string.split_merge_notice) else message)
            .setPositiveButton(android.R.string.ok,null)
        if (matches) builder.setNeutralButton(R.string.split_merge_save,null)
        val dialog = builder.create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        if (matches) dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            if (trail !== selectedTrail) return@setOnClickListener
            consumeScopedDialog(dialog,tab,snapshot) {
                // A match is not publication authority. The normal merge path
                // re-admits the exact rows, rereads and verifies all source bytes.
                prepareImportedMerge(manifestEntry,ordered,snapshot,tab,check.manifest)
            }
        }
    }

    private fun showImportedPartResult(matches: Boolean, index: Int, entry: DirectoryEntry) {
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.split_verify_action)
            .setMessage(getString(if (matches) R.string.split_verify_match else R.string.split_verify_mismatch,
                index+1,DisplayLabel.safe(entry.displayName)))
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun showSplitManifest(manifest: SplitMerge.Manifest, entry: DirectoryEntry,
                                  snapshot: DirectoryResult.Entries) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot) || !SplitManifestPreview.eligible(entry,snapshot)) return
        propertiesDialog?.dismiss()
        val parts = manifest.parts
        val plan = SplitManifestExport.from(manifest)
        val exportManifest = Button(this).apply {
            text = getString(R.string.split_manifest_export)
        }
        val picker = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_item,
                parts.map { getString(R.string.split_part_label,it.index+1,it.bytes) }).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            contentDescription = getString(R.string.split_part_choose)
            isSaveEnabled = false
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.split_manifest_notice,parts.size,manifest.bytes)
                isSaveEnabled = false
            })
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.split_part_notice)
                isSaveEnabled = false
            })
            addView(picker)
            addView(exportManifest)
            addView(TextView(this@MainActivity).apply {
                text = SplitMerge.encode(manifest)
                typeface = Typeface.MONOSPACE
                textDirection = View.TEXT_DIRECTION_LTR
                isSaveEnabled = false
            })
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.split_manifest_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setNeutralButton(R.string.split_part_export,null)
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            val part = parts.getOrNull(picker.selectedItemPosition) ?: return@setOnClickListener
            consumeScopedDialog(dialog,tab,snapshot) {
                prepareSplitExport(entry,snapshot,tab,manifest,plan,part.index)
            }
        }
        exportManifest.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) {
                prepareSplitExport(entry,snapshot,tab,manifest,plan,null)
            }
        }
    }

    private fun prepareSplitExport(entry: DirectoryEntry, snapshot: DirectoryResult.Entries,
                                   tab: ExplorerTab<Uri>, manifest: SplitMerge.Manifest,
                                   plan: SplitManifestExport, index: Int?) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        val selected = tab.root
        val authority = selected.authority ?: return
        val selectedTrail = tab.trail
        val mime = if (index == null) SplitManifestExport.MIME else "application/octet-stream"
        val name = if (index == null) plan.name else plan.partName(index)
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportLoading = true
        exportNotice = null
        message = null
        render()
        try {
            task = worker.submit {
                var denied = false
                val prepared = try {
                    val stager = AppCopyWorkspace.get(applicationContext)
                    val reader = SafSplitManifestReader(applicationContext)
                    val id = UUID.randomUUID()
                    val receipt = if (index == null)
                        reader.stageManifest(selected,selectedTrail.currentId,entry,snapshot,cancellation,plan,stager,id)
                    else reader.stagePart(selected,selectedTrail.currentId,entry,snapshot,cancellation,manifest,index,stager,id)
                    cancellation.throwIfCanceled()
                    val request = SafNewDocumentExporter(applicationContext,stager).createIntent(name,mime)
                    PendingExport(receipt,authority,entry.documentId,mime,
                        sourceScope=ExportSourceScope.capture(selected,selectedTrail.currentId,listOf(entry),snapshot)) to request
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || tree != selected ||
                        trail !== selectedTrail || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportLoading = false
                    if (denied || !isGrantedTree(selected)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        exportNotice = R.string.export_interrupted
                        render()
                    } else if (prepared == null) {
                        exportNotice = R.string.export_failed
                        render()
                    } else launchExportPicker(prepared.first,prepared.second)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.export_failed
            render()
        }
    }

    private fun showChecksum(evidence: StagedCopyEvidence, entry: DirectoryEntry,
                             snapshot: DirectoryResult.Entries, tabId: Long) {
        val tab = tabs.active?.takeIf { it.id == tabId } ?: return
        if (!allowScopedSnapshot(tab,snapshot) || !FileChecksum.eligible(entry,snapshot)) return
        propertiesDialog?.dismiss()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
        }
        content.addView(TextView(this).apply {
            text = getString(if (entry.sizeBytes == null) R.string.checksum_unknown_notice
                else R.string.checksum_notice,evidence.bytes)
        })
        content.addView(TextView(this).apply {
            text = evidence.sha256
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            textDirection = View.TEXT_DIRECTION_LTR
            isSaveEnabled = false
        })
        val expected = EditText(this).apply {
            hint = getString(R.string.checksum_expected)
            contentDescription = getString(R.string.checksum_expected)
            isSingleLine = true
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            // An oversized paste must invalidate any previous valid value.
            filters = arrayOf(InputFilter { _,start,end,dest,dstart,dend ->
                FileChecksum.overflowReplacement(dest.length - (dend-dstart),end-start)
            })
        }
        val status = TextView(this).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            isSaveEnabled = false
        }
        val check = Button(this).apply { setText(R.string.checksum_compare) }
        content.addView(expected)
        content.addView(check)
        content.addView(status)
        val dialog = AlertDialog.Builder(this).setTitle(R.string.checksum_title)
            .setView(content).setNeutralButton(R.string.manifest_title,null)
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        expected.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { status.text = "" }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        check.setOnClickListener {
            if (propertiesDialog !== dialog || !dialog.isShowing ||
                !allowScopedSnapshot(tab,snapshot)) return@setOnClickListener
            status.setText(when (FileChecksum.matches(evidence,expected.text.toString())) {
                true -> R.string.checksum_match
                false -> R.string.checksum_mismatch
                null -> R.string.checksum_invalid
            })
        }
        dialog.setOnDismissListener {
            expected.text?.clear()
            status.text = ""
            if (propertiesDialog === dialog) propertiesDialog = null
        }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) {
                showChecksumManifest(evidence,entry,snapshot,tabId)
            }
        }
    }

    private fun showChecksumManifest(evidence: StagedCopyEvidence, entry: DirectoryEntry,
                                     snapshot: DirectoryResult.Entries, tabId: Long) {
        val tab = tabs.active?.takeIf { it.id == tabId } ?: return
        if (!allowScopedSnapshot(tab,snapshot) || !FileChecksum.eligible(entry,snapshot)) return
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
        }
        content.addView(TextView(this).apply {
            text = getString(R.string.manifest_notice,DisplayLabel.safe(entry.displayName))
        })
        val input = EditText(this).apply {
            hint = getString(R.string.manifest_input)
            contentDescription = getString(R.string.manifest_input)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            minLines = 3
            maxLines = 6
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters = arrayOf(InputFilter { _,start,end,dest,dstart,dend ->
                ChecksumManifest.overflowReplacement(dest.length-(dend-dstart),end-start)
            })
        }
        val status = TextView(this).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            isSaveEnabled = false
        }
        val check = Button(this).apply { setText(R.string.checksum_compare) }
        content.addView(input)
        content.addView(check)
        content.addView(status)
        val generated = ChecksumManifest.generate(evidence,entry,snapshot)
        val candidates = if (generated == null) emptyList() else snapshot.entries.filter {
            ChecksumManifest.importEligible(it,entry,snapshot)
        }
        val choose = Button(this).apply {
            setText(R.string.manifest_file_choose)
            isEnabled = candidates.isNotEmpty()
        }
        content.addView(choose)
        val dialog = AlertDialog.Builder(this).setTitle(R.string.manifest_title)
            .setView(ScrollView(this).apply { addView(content) })
            .apply { if (generated != null) setNeutralButton(R.string.manifest_export,null) }
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { status.text = "" }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        check.setOnClickListener {
            if (propertiesDialog !== dialog || !dialog.isShowing ||
                !allowScopedSnapshot(tab,snapshot)) return@setOnClickListener
            status.setText(when (ChecksumManifest.compare(evidence,entry,snapshot,input.text.toString())) {
                ChecksumManifest.Outcome.MATCH -> R.string.checksum_match
                ChecksumManifest.Outcome.MISMATCH -> R.string.checksum_mismatch
                ChecksumManifest.Outcome.NOT_LISTED -> R.string.manifest_not_listed
                ChecksumManifest.Outcome.INVALID -> R.string.manifest_invalid
            })
        }
        dialog.setOnDismissListener {
            input.text?.clear()
            status.text = ""
            if (propertiesDialog === dialog) propertiesDialog = null
        }
        dialog.show()
        choose.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) {
                chooseManifestFile(ManifestFileCheck(entry,evidence),candidates,tab,snapshot)
            }
        }
        if (generated != null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) {
                confirmChecksumManifestExport(evidence,entry,snapshot,tab)
            }
        }
    }

    private fun chooseManifestFile(check: ManifestFileCheck, candidates: List<DirectoryEntry>,
                                   tab: ExplorerTab<Uri>, snapshot: DirectoryResult.Entries) {
        if (!allowScopedSnapshot(tab,snapshot) || candidates.isEmpty()) return
        propertiesDialog?.dismiss()
        lateinit var dialog: AlertDialog
        dialog = AlertDialog.Builder(this).setTitle(R.string.manifest_file_choose)
            .setItems(candidates.map { DisplayLabel.safe(it.displayName) }.toTypedArray()) { _, index ->
                val manifest = candidates.getOrNull(index) ?: return@setItems
                consumeScopedDialog(dialog,tab,snapshot) {
                    preview(manifest,snapshot,mode=PreviewMode.CHECKSUM_MANIFEST_FILE,manifestCheck=check)
                }
            }.setNegativeButton(android.R.string.cancel,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun showManifestFileResult(outcome: ChecksumManifest.Outcome, manifest: DirectoryEntry,
                                       snapshot: DirectoryResult.Entries, tab: ExplorerTab<Uri>,
                                       check: ManifestFileCheck) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        val status = getString(when (outcome) {
            ChecksumManifest.Outcome.MATCH -> R.string.checksum_match
            ChecksumManifest.Outcome.MISMATCH -> R.string.checksum_mismatch
            ChecksumManifest.Outcome.NOT_LISTED -> R.string.manifest_not_listed
            ChecksumManifest.Outcome.INVALID -> R.string.manifest_invalid
        })
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.manifest_title)
            .setMessage(getString(R.string.manifest_file_result,DisplayLabel.safe(manifest.displayName),
                DisplayLabel.safe(check.source.displayName),status))
            .setPositiveButton(android.R.string.ok,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun confirmChecksumManifestExport(evidence: StagedCopyEvidence, entry: DirectoryEntry,
                                               snapshot: DirectoryResult.Entries, tab: ExplorerTab<Uri>) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        val generated = ChecksumManifest.generate(evidence,entry,snapshot) ?: return
        if (tab.root.authority == null) return
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.manifest_export)
            .setMessage(getString(R.string.manifest_export_notice,generated.trimEnd('\n')))
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.export_prepare,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) {
                val bytes = generated.toByteArray(Charsets.UTF_8)
                preparePrivateTextExport("checksum.sha256.txt","text/plain",bytes.size.toLong(),
                    ChecksumManifest.MAX_EXPORT_BYTES.toLong(),
                    source=ExportSourceScope.capture(tab.root,tab.trail.currentId,listOf(entry),snapshot)) {
                        java.io.ByteArrayInputStream(bytes)
                    }
            }
        }
    }

    private fun showDraft(draft: TextDraft, entry: DirectoryEntry,
                          snapshot: DirectoryResult.Entries, tabId: Long,
                          edited: String = draft.original,
                          filename: String = DraftExport.suggestedName(entry.displayName),
                          restored: Boolean = false) {
        val tab = tabs.active?.takeIf { it.id == tabId } ?: return
        if (!allowScopedSnapshot(tab,snapshot) || !TextDraftPolicy.eligible(entry,snapshot)) return
        propertiesDialog?.dismiss()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        content.addView(TextView(this).apply { text = getString(R.string.draft_notice) })
        val editGuard = BoundedEdit(TextDraftPolicy.MAX_CHARS)
        val nameGuard = BoundedEdit(255)
        val findGuard = BoundedEdit(DraftReplaceSession.MAX_TERM)
        val replaceGuard = BoundedEdit(DraftReplaceSession.MAX_TERM)
        val guards = listOf(editGuard,nameGuard,findGuard,replaceGuard)
        fun rejectedInput() = guards.any { it.rejected }
        val editor = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            typeface = Typeface.MONOSPACE
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setText(edited)
            contentDescription = getString(R.string.draft_open)
        }
        val status = TextView(this).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            isSaveEnabled = false
            text = getString(if (restored) R.string.draft_restored else R.string.draft_unchecked)
        }
        content.addView(editor, LinearLayout.LayoutParams(-1, dp(240)))
        content.addView(status)
        val name = EditText(this).apply {
            hint = getString(R.string.draft_filename)
            contentDescription = getString(R.string.draft_filename)
            isSingleLine = true
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(filename)
        }
        content.addView(name)
        val replacementSession = DraftReplaceSession(draft)
        var applyingReplacement = false
        fun literalField(label: Int) = EditText(this).apply {
            hint = getString(label)
            contentDescription = getString(label)
            isSingleLine = true
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS

        }
        val find = literalField(R.string.draft_find_literal)
        val replacement = literalField(R.string.draft_replace_literal)
        val reviewStatus = TextView(this).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            isSaveEnabled = false
        }
        val previewButton = Button(this).apply { setText(R.string.draft_replace_preview) }
        val applyButton = Button(this).apply { setText(R.string.draft_replace_apply); isEnabled = false }
        val undoButton = Button(this).apply { setText(R.string.draft_replace_undo); isEnabled = false }
        val rejectedNotice = TextView(this).apply {
            setText(R.string.input_rejected_notice)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = View.GONE
        }
        val acknowledge = Button(this).apply {
            setText(R.string.input_rejected_acknowledge)
            visibility = View.GONE
        }
        content.addView(rejectedNotice, 0)
        content.addView(acknowledge, 1)
        content.addView(find)
        content.addView(replacement)
        content.addView(previewButton)
        content.addView(reviewStatus)
        content.addView(applyButton)
        content.addView(undoButton)
        fun updateReplacementControls() {
            applyButton.isEnabled = !rejectedInput() && replacementSession.canApply
            undoButton.isEnabled = !rejectedInput() && replacementSession.canUndo
            previewButton.isEnabled = !rejectedInput()
        }
        fun showRejectedInput() {
            replacementSession.edited()
            reviewStatus.text = ""
            rejectedNotice.visibility = View.VISIBLE
            acknowledge.visibility = View.VISIBLE
            updateReplacementControls()
        }
        fun bind(field: EditText, guard: BoundedEdit) {
            field.filters = arrayOf(InputFilter { _,start,end,dest,dstart,dend ->
                guard.filter(end-start,dest,dstart,dend)?.also { showRejectedInput() }
            })
        }
        bind(editor,editGuard)
        bind(name,nameGuard)
        bind(find,findGuard)
        bind(replacement,replaceGuard)
        val termWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                replacementSession.invalidatePreview()
                reviewStatus.text = ""
                updateReplacementControls()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        }
        find.addTextChangedListener(termWatcher)
        replacement.addTextChangedListener(termWatcher)
        editor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                status.text = getString(R.string.draft_unchecked)
                if (!applyingReplacement) replacementSession.edited()
                reviewStatus.text = ""
                updateReplacementControls()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.draft_open)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(R.string.draft_check, null)
            .setNeutralButton(R.string.draft_export, null)
            .setNegativeButton(R.string.draft_discard, null)
            .setCancelable(false)
            .create()
        propertiesDialog = dialog
        dialog.setOnDismissListener {
            replacementSession.edited()
            editor.text?.clear()
            name.text?.clear()
            find.text?.clear()
            replacement.text?.clear()
            reviewStatus.text = ""
            if (propertiesDialog === dialog) propertiesDialog = null
        }
        dialog.show()
        fun currentDraft() = propertiesDialog === dialog && dialog.isShowing &&
            allowScopedSnapshot(tab,snapshot)
        acknowledge.setOnClickListener {
            if (!currentDraft() || !rejectedInput()) return@setOnClickListener
            guards.forEach { it.acknowledge() }
            rejectedNotice.visibility = View.GONE
            acknowledge.visibility = View.GONE
            status.setText(R.string.draft_unchecked)
            updateReplacementControls()
        }
        previewButton.setOnClickListener {
            if (!currentDraft() || rejectedInput()) return@setOnClickListener
            try {
                val review = replacementSession.preview(editor.text.toString(),
                    find.text.toString(),replacement.text.toString())
                reviewStatus.text = if (review.matches == 0) getString(R.string.draft_replace_none)
                    else getString(R.string.draft_replace_review,review.matches,review.bytes,review.excerpt)
                if (review.first >= 0) editor.setSelection(review.first,review.end)
            } catch (_: java.io.IOException) {
                reviewStatus.text = getString(R.string.draft_replace_invalid)
            }
            updateReplacementControls()
        }
        fun setReplacementText(value: String) {
            applyingReplacement = true
            try { editor.setText(value) } finally { applyingReplacement = false }
            updateReplacementControls()
        }
        applyButton.setOnClickListener {
            if (!currentDraft() || rejectedInput()) return@setOnClickListener
            val next = replacementSession.apply(editor.text.toString())
            if (next != null) {
                setReplacementText(next)
                reviewStatus.text = getString(R.string.draft_replace_applied)
            } else reviewStatus.text = getString(R.string.draft_replace_invalid)
            updateReplacementControls()
        }
        undoButton.setOnClickListener {
            if (!currentDraft() || rejectedInput()) return@setOnClickListener
            val previous = replacementSession.undo(editor.text.toString())
            if (previous != null) {
                setReplacementText(previous)
                reviewStatus.text = getString(R.string.draft_replace_undone)
            } else reviewStatus.text = getString(R.string.draft_replace_invalid)
            updateReplacementControls()
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            if (!currentDraft() || rejectedInput()) return@setOnClickListener
            val filename = name.text.toString()
            if (!DraftExport.validName(filename, entry.displayName)) {
                status.text = getString(R.string.draft_bad_name)
                return@setOnClickListener
            }
            val candidate = editor.text.toString()
            val payload = try {
                DraftExport.prepare(entry, snapshot, draft, candidate, filename)
            } catch (_: java.io.IOException) {
                status.text = getString(R.string.draft_invalid)
                return@setOnClickListener
            }
            prepareDraftExport(payload, snapshot, tabId) {
                showDraft(draft, entry, snapshot, tabId, candidate, filename, restored = true)
            }
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (!currentDraft() || rejectedInput()) return@setOnClickListener
            try {
                val stats = draft.check(editor.text.toString())
                status.text = getString(if (stats.changed) R.string.draft_changed else R.string.draft_unchanged,
                    stats.chars, stats.bytes, stats.lines)
            } catch (_: java.io.IOException) {
                status.text = getString(R.string.draft_invalid)
            }
        }
    }

    private fun showTarPreview(observed: ArchivePreviewObservation<List<TarMember>>,entry: DirectoryEntry,
                               snapshot: DirectoryResult.Entries,tab: ExplorerTab<Uri>) {
        if (!allowScopedEntry(tab,snapshot,entry)) return
        val members = observed.value
        val notice = getString(R.string.tar_notice,members.size) + "\n\n" +
            getString(R.string.structured_preview_digest,observed.evidence.sha256)
        val labels = members.map(ZipMemberView::tarLabel)
        val rows = members.mapIndexed { index, member ->
            val name = labels[index]
            if (member.directory) getString(R.string.zip_folder_row,name)
            else getString(R.string.tar_file_row,name,android.text.format.Formatter.formatFileSize(this,member.bytes))
        }
        showArchiveMemberList(R.string.tar_preview_title,notice,labels,rows,tab,snapshot,entry,
            observed.evidence.sha256,{ index -> !members[index].directory }) { index ->
            confirmTarMember(entry,snapshot,tab,observed.evidence,members[index])
        }
    }

    private fun confirmTarMember(entry: DirectoryEntry,snapshot: DirectoryResult.Entries,tab: ExplorerTab<Uri>,
                                 evidence: StagedCopyEvidence,member: TarMember) {
        if (!allowScopedSnapshot(tab,snapshot) || !TarArchive.eligible(entry,snapshot) || member.directory) return
        val name = member.name.substringAfterLast('/')
        if (DestinationNamePolicy.rejection(name) != null) return
        val builder = AlertDialog.Builder(this).setTitle(R.string.tar_extract_title)
            .setMessage(getString(R.string.tar_extract_confirm,member.name,name))
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.export_prepare,null)
        if (TarArchive.textEligible(member)) builder.setNeutralButton(R.string.zip_member_text,null)
        val dialog = builder.create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) { prepareTarMember(entry,snapshot,tab,evidence,member) }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) {
                previewTarMemberText(entry,snapshot,tab,evidence,member)
            }
        }
    }

    private fun previewTarMemberText(entry: DirectoryEntry,snapshot: DirectoryResult.Entries,
                                     tab: ExplorerTab<Uri>,evidence: StagedCopyEvidence,member: TarMember) {
        if (!allowScopedSnapshot(tab,snapshot) || !TarArchive.eligible(entry,snapshot) ||
            !TarArchive.textEligible(member)) return
        val selected = tab.root
        val selectedTrail = tab.trail
        selection.end()
        passiveResult = null
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        previewLoading = true
        message = null
        render()
        try {
            task = worker.submit {
                var denied = false
                val text = try {
                    AppTarArchive.readMemberText(applicationContext,selected,selectedTrail.currentId,
                        entry,snapshot,cancellation,evidence,member).also { cancellation.throwIfCanceled() }
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab ||
                        tree != selected || trail !== selectedTrail || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    previewLoading = false
                    if (denied || !previewGrantsPresent(selected,selectedTrail.currentId,entry)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        render()
                    } else if (text == null) {
                        message = R.string.zip_member_text_failed
                        render()
                    } else {
                        render()
                        showTarMemberText(text,entry,snapshot,tab,evidence,member)
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            message = R.string.zip_member_text_failed
            render()
        }
    }

    private fun showTarMemberText(value: TextPreview,entry: DirectoryEntry,snapshot: DirectoryResult.Entries,
                                  tab: ExplorerTab<Uri>,evidence: StagedCopyEvidence,member: TarMember) {
        if (!allowScopedSnapshot(tab,snapshot) ||
            !previewGrantsPresent(tab.root,tab.trail.currentId,entry)) return
        propertiesDialog?.dismiss()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16),dp(12),dp(16),dp(12))
            addView(TextView(this@MainActivity).apply {
                text = ZipMemberView.tarLabel(member) + "\n" + getString(R.string.tar_member_text_notice) +
                    if (value.truncated) "\n"+getString(R.string.docx_text_truncated) else ""
                isSaveEnabled = false
            })
            addView(TextView(this@MainActivity).apply {
                autoLinkMask = 0
                linksClickable = false
                isSaveEnabled = false
                text = value.text.ifEmpty { getString(R.string.docx_text_empty) }
            })
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.zip_member_text)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(android.R.string.ok,null)
            .setNegativeButton(R.string.tar_extract_title,null)
            .setNeutralButton(R.string.tar_preview_title,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) {
                confirmTarMember(entry,snapshot,tab,evidence,member)
            }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) { preview(entry,snapshot,mode=PreviewMode.TAR) }
        }
    }

    private fun prepareTarMember(entry: DirectoryEntry,snapshot: DirectoryResult.Entries,tab: ExplorerTab<Uri>,
                                 evidence: StagedCopyEvidence,member: TarMember) {
        if (!allowScopedSnapshot(tab,snapshot) || !TarArchive.eligible(entry,snapshot) || member.directory) return
        val selected = tab.root
        val authority = selected.authority ?: return
        val selectedTrail = tab.trail
        val mime = "application/octet-stream"
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportLoading = true
        exportNotice = null
        message = null
        render()
        try {
            task = worker.submit {
                var denied = false
                val prepared = try {
                    val stager = AppCopyWorkspace.get(applicationContext)
                    val receipt = AppTarArchive.stage(applicationContext,selected,selectedTrail.currentId,
                        entry,snapshot,cancellation,evidence,member,stager,UUID.randomUUID())
                    cancellation.throwIfCanceled()
                    val request = SafNewDocumentExporter(applicationContext,stager)
                        .createIntent(member.name.substringAfterLast('/'),mime)
                    PendingExport(receipt,authority,entry.documentId,mime,
                        sourceScope=ExportSourceScope.capture(selected,selectedTrail.currentId,listOf(entry),snapshot)) to request
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || tree != selected ||
                        trail !== selectedTrail || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportLoading = false
                    if (denied || !previewGrantsPresent(selected,selectedTrail.currentId,entry)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        exportNotice = R.string.export_interrupted
                        render()
                    } else if (prepared == null) {
                        exportNotice = R.string.tar_unavailable
                        render()
                    } else launchExportPicker(prepared.first,prepared.second)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.tar_unavailable
            render()
        }
    }

    private fun showZipPreview(observed: ArchivePreviewObservation<List<ZipMember>>,
                               entry: DirectoryEntry, snapshot: DirectoryResult.Entries, tabId: Long) {
        val tab = tabs.active?.takeIf { it.id == tabId } ?: return
        if (!allowScopedEntry(tab,snapshot,entry)) return
        val members = observed.value
        val notice = getString(R.string.zip_preview_notice, members.size) + "\n\n" +
            getString(R.string.structured_preview_digest,observed.evidence.sha256)
        val labels = members.map(ZipMemberView::label)
        val rows = members.mapIndexed { index, member ->
            val name = labels[index]
            if (member.directory) getString(R.string.zip_folder_row, name)
            else getString(R.string.zip_file_row, name,
                android.text.format.Formatter.formatFileSize(this, member.bytes),
                android.text.format.Formatter.formatFileSize(this, member.compressedBytes))
        }
        showArchiveMemberList(R.string.preview_zip,notice,labels,rows,tab,snapshot,entry,
            observed.evidence.sha256,{ index -> ZipExtractionPolicy.eligible(members[index]) }) { index ->
            confirmZipMemberExport(entry,snapshot,tab,observed.evidence,members[index])
        }
    }

    /** Search only displayed labels and map each visible row back to its immutable
     * observed archive member. Both archive formats share the same dialog guards. */
    private fun showArchiveMemberList(title: Int,notice: String,labels: List<String>,rows: List<String>,
                                      tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,entry: DirectoryEntry,digest: String,
                                      eligible: (Int) -> Boolean,selectMember: (Int) -> Unit) {
        if (!allowScopedEntry(tab,snapshot,entry) || labels.size != rows.size) return
        propertiesDialog?.dismiss()
        val builder = AlertDialog.Builder(this)
            .setTitle(title)
            .setNeutralButton(R.string.checksum_compare,null)
            .setPositiveButton(android.R.string.ok, null)
        val input = EditText(this).apply {
            hint = getString(R.string.zip_filter_input)
            contentDescription = getString(R.string.zip_filter_input)
            isSingleLine = true
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter { _,start,end,dest,dstart,dend ->
                EntryView.overflowReplacement(dest.length-(dend-dstart),end-start)
            })
        }
        val status = TextView(this).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            isSaveEnabled = false
            text = getString(R.string.zip_filter_count,rows.size,rows.size)
        }
        val applyFilter = Button(this).apply { setText(R.string.zip_filter_apply) }
        val rowAdapter = ArrayAdapter(this,android.R.layout.simple_list_item_1,rows.toMutableList())
        var shownIndices = rows.indices.toList()
        lateinit var memberDialog: AlertDialog
        if (rows.isEmpty()) builder.setMessage(notice + "\n\n" + getString(R.string.zip_empty))
        else {
            // Selection is tied to the exact filtered member index.
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(8))
                addView(TextView(this@MainActivity).apply { text = notice; isSaveEnabled = false })
                addView(TextView(this@MainActivity).apply { setText(R.string.zip_filter_notice) })
                addView(input)
                addView(applyFilter)
                addView(status)
                addView(ListView(this@MainActivity).apply {
                    adapter = rowAdapter
                    isSaveEnabled = false
                    setOnItemClickListener { _,_,position,_ ->
                        val index = shownIndices.getOrNull(position)
                            ?: return@setOnItemClickListener
                        if (index !in rows.indices || propertiesDialog !== memberDialog || !memberDialog.isShowing ||
                            !allowScopedEntry(tab,snapshot,entry)) return@setOnItemClickListener
                        if (!eligible(index)) {
                            status.setText(R.string.zip_extract_unsupported)
                            return@setOnItemClickListener
                        }
                        consumeScopedDialog(memberDialog,tab,snapshot) { selectMember(index) }
                    }
                }, LinearLayout.LayoutParams(-1, dp(220)))
            }
            builder.setView(ScrollView(this).apply { addView(content) })
        }
        val dialog = builder.create()
        memberDialog = dialog
        propertiesDialog = dialog
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                status.setText(R.string.zip_filter_pending)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        applyFilter.setOnClickListener {
            if (propertiesDialog !== dialog || !dialog.isShowing ||
                !allowScopedEntry(tab,snapshot,entry)) return@setOnClickListener
            val selected = ZipMemberView.matchingIndices(labels,input.text.toString())
            rowAdapter.setNotifyOnChange(false)
            rowAdapter.clear()
            shownIndices = selected.orEmpty()
            if (selected == null) status.setText(R.string.zip_filter_invalid)
            else {
                rowAdapter.addAll(selected.map { rows[it] })
                status.text = getString(R.string.zip_filter_count,selected.size,rows.size)
            }
            rowAdapter.notifyDataSetChanged()
        }
        dialog.setOnDismissListener {
            input.text?.clear()
            if (propertiesDialog === dialog) propertiesDialog = null
        }
        dialog.show()
        bindPreviewDigestComparison(dialog,tab,snapshot,entry,digest)
    }

    private fun confirmGzipExtraction(entry: DirectoryEntry,snapshot: DirectoryResult.Entries,tab: ExplorerTab<Uri>) {
        if (!allowScopedSnapshot(tab,snapshot) || !GzipExtraction.eligible(entry,snapshot)) return
        val name = GzipExtraction.outputName(entry.displayName) ?: return
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(R.string.gzip_extract_title)
            .setMessage(getString(R.string.gzip_extract_confirm,DisplayLabel.safe(entry.displayName),name))
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.export_prepare,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) { prepareGzipExtraction(entry,snapshot,tab,name) }
        }
    }

    private fun confirmJpegScrub(entry: DirectoryEntry,snapshot: DirectoryResult.Entries,tab: ExplorerTab<Uri>,
                                 png: Boolean = false) {
        if (!allowScopedSnapshot(tab,snapshot) ||
            !(if (png) PngScrub.eligible(entry,snapshot) else JpegScrub.eligible(entry,snapshot))) return
        val name = (if (png) PngScrub.outputName(entry.displayName) else JpegScrub.outputName(entry.displayName)) ?: return
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this).setTitle(if (png) R.string.png_scrub_title else R.string.jpeg_scrub_title)
            .setMessage(getString(if (png) R.string.png_scrub_confirm else R.string.jpeg_scrub_confirm,
                DisplayLabel.safe(entry.displayName),name))
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.export_prepare,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) { prepareJpegScrub(entry,snapshot,tab,name,png) }
        }
    }

    private fun prepareJpegScrub(entry: DirectoryEntry,snapshot: DirectoryResult.Entries,
                                 tab: ExplorerTab<Uri>,name: String,png: Boolean) {
        if (!allowScopedSnapshot(tab,snapshot) ||
            !(if (png) PngScrub.eligible(entry,snapshot) else JpegScrub.eligible(entry,snapshot)) ||
            name != (if (png) PngScrub.outputName(entry.displayName) else JpegScrub.outputName(entry.displayName))) return
        val selected = tab.root
        val authority = selected.authority ?: return
        val selectedTrail = tab.trail
        val mime = if (png) "image/png" else "image/jpeg"
        val failure = if (png) R.string.png_scrub_failed else R.string.jpeg_scrub_failed
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportLoading = true
        exportNotice = null
        message = null
        render()
        try {
            task = worker.submit {
                var denied = false
                val prepared = try {
                    val stager = AppCopyWorkspace.get(applicationContext)
                    val id = UUID.randomUUID()
                    val receipt = if (png) AppPngScrub.stage(applicationContext,selected,selectedTrail.currentId,
                        entry,snapshot,cancellation,stager,id)
                    else AppJpegScrub.stage(applicationContext,selected,selectedTrail.currentId,
                        entry,snapshot,cancellation,stager,id)
                    cancellation.throwIfCanceled()
                    val request = SafNewDocumentExporter(applicationContext,stager).createIntent(name,mime)
                    PendingExport(receipt,authority,entry.documentId,mime,
                        sourceScope=ExportSourceScope.capture(selected,selectedTrail.currentId,listOf(entry),snapshot)) to request
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || tree != selected ||
                        trail !== selectedTrail || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportLoading = false
                    if (denied || !previewGrantsPresent(selected,selectedTrail.currentId,entry)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        exportNotice = R.string.export_interrupted
                        render()
                    } else if (prepared == null) {
                        exportNotice = failure
                        render()
                    } else launchExportPicker(prepared.first,prepared.second)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = failure
            render()
        }
    }

    private fun prepareGzipExtraction(entry: DirectoryEntry,snapshot: DirectoryResult.Entries,
                                      tab: ExplorerTab<Uri>,name: String) {
        if (!allowScopedSnapshot(tab,snapshot) || !GzipExtraction.eligible(entry,snapshot) ||
            name != GzipExtraction.outputName(entry.displayName)) return
        val selected = tab.root
        val authority = selected.authority ?: return
        val selectedTrail = tab.trail
        val mime = "application/octet-stream"
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportLoading = true
        exportNotice = null
        message = null
        render()
        try {
            task = worker.submit {
                var denied = false
                val prepared = try {
                    val stager = AppCopyWorkspace.get(applicationContext)
                    val receipt = AppGzipExtraction.stage(applicationContext,selected,selectedTrail.currentId,
                        entry,snapshot,cancellation,stager,UUID.randomUUID())
                    cancellation.throwIfCanceled()
                    val request = SafNewDocumentExporter(applicationContext,stager).createIntent(name,mime)
                    PendingExport(receipt,authority,entry.documentId,mime,
                        sourceScope=ExportSourceScope.capture(selected,selectedTrail.currentId,listOf(entry),snapshot)) to request
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || tree != selected ||
                        trail !== selectedTrail || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportLoading = false
                    if (denied || !previewGrantsPresent(selected,selectedTrail.currentId,entry)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        exportNotice = R.string.export_interrupted
                        render()
                    } else if (prepared == null) {
                        exportNotice = R.string.gzip_extract_failed
                        render()
                    } else launchExportPicker(prepared.first,prepared.second)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.gzip_extract_failed
            render()
        }
    }

    private fun confirmZipMemberExport(entry: DirectoryEntry, snapshot: DirectoryResult.Entries,
                                       tab: ExplorerTab<Uri>, evidence: StagedCopyEvidence, member: ZipMember) {
        if (!allowScopedSnapshot(tab,snapshot) || !ZipPreviewPolicy.eligible(entry,snapshot) ||
            !ZipExtractionPolicy.eligible(member)) return
        val builder = AlertDialog.Builder(this).setTitle(R.string.zip_extract_title)
            .setMessage(getString(R.string.zip_extract_confirm,member.name,
                android.text.format.Formatter.formatFileSize(this,member.bytes)))
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.zip_extract_title,null)
        if (ZipMemberTextPolicy.eligible(member)) builder.setNeutralButton(R.string.zip_member_text,null)
        val dialog = builder.create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) {
                prepareZipMemberExport(entry,snapshot,tab,evidence,member)
            }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) {
                previewZipMemberText(entry,snapshot,tab,evidence,member)
            }
        }
    }

    private fun previewZipMemberText(entry: DirectoryEntry,snapshot: DirectoryResult.Entries,
                                     tab: ExplorerTab<Uri>,evidence: StagedCopyEvidence,member: ZipMember) {
        if (!allowScopedSnapshot(tab,snapshot) || !ZipPreviewPolicy.eligible(entry,snapshot) ||
            !ZipMemberTextPolicy.eligible(member)) return
        val selected = tab.root
        val selectedTrail = tab.trail
        selection.end()
        passiveResult = null
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        previewLoading = true
        message = null
        render()
        try {
            task = worker.submit {
                var denied = false
                val text = try {
                    AppZipPreview.readMemberText(applicationContext,selected,selectedTrail.currentId,
                        entry,snapshot,cancellation,evidence,member).also { cancellation.throwIfCanceled() }
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab ||
                        tree != selected || trail !== selectedTrail || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    previewLoading = false
                    if (denied || !previewGrantsPresent(selected,selectedTrail.currentId,entry)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        render()
                    } else if (text == null) {
                        message = R.string.zip_member_text_failed
                        render()
                    } else {
                        render()
                        showZipMemberText(text,entry,snapshot,tab,evidence,member)
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            message = R.string.zip_member_text_failed
            render()
        }
    }

    private fun showZipMemberText(value: TextPreview,entry: DirectoryEntry,snapshot: DirectoryResult.Entries,
                                  tab: ExplorerTab<Uri>,evidence: StagedCopyEvidence,member: ZipMember) {
        if (!allowScopedSnapshot(tab,snapshot) ||
            !previewGrantsPresent(tab.root,tab.trail.currentId,entry)) return
        propertiesDialog?.dismiss()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16),dp(12),dp(16),dp(12))
            addView(TextView(this@MainActivity).apply {
                text = ZipMemberView.label(member) + "\n" + getString(R.string.zip_member_text_notice) +
                    if (value.truncated) "\n"+getString(R.string.docx_text_truncated) else ""
                isSaveEnabled = false
            })
            addView(TextView(this@MainActivity).apply {
                autoLinkMask = 0
                linksClickable = false
                isSaveEnabled = false
                text = value.text.ifEmpty { getString(R.string.docx_text_empty) }
            })
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.zip_member_text)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(android.R.string.ok,null)
            .setNegativeButton(R.string.zip_extract_title,null)
            .setNeutralButton(R.string.preview_zip,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) {
                confirmZipMemberExport(entry,snapshot,tab,evidence,member)
            }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) { preview(entry,snapshot,mode=PreviewMode.ZIP) }
        }
    }

    private fun prepareZipMemberExport(entry: DirectoryEntry, snapshot: DirectoryResult.Entries,
                                       tab: ExplorerTab<Uri>, evidence: StagedCopyEvidence, member: ZipMember) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        val selected = tab.root
        val authority = selected.authority ?: return
        val selectedTrail = tab.trail
        val mime = "application/octet-stream"
        selection.end()
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        exportLoading = true
        exportNotice = null
        message = null
        render()
        try {
            task = worker.submit {
                var denied = false
                val prepared = try {
                    val stager = AppCopyWorkspace.get(applicationContext)
                    val receipt = AppZipPreview.stageMember(applicationContext,selected,
                        selectedTrail.currentId,entry,snapshot,cancellation,evidence,member,stager,UUID.randomUUID())
                    cancellation.throwIfCanceled()
                    val request = SafNewDocumentExporter(applicationContext,stager)
                        .createIntent(ZipExtractionPolicy.name(member),mime)
                    PendingExport(receipt,authority,entry.documentId,mime,
                        sourceScope=ExportSourceScope.capture(selected,selectedTrail.currentId,listOf(entry),snapshot)) to request
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || tree != selected ||
                        trail !== selectedTrail || result !== snapshot) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    exportLoading = false
                    if (denied || !previewGrantsPresent(selected,selectedTrail.currentId,entry)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        exportNotice = R.string.export_interrupted
                        render()
                    } else if (prepared == null) {
                        exportNotice = R.string.export_failed
                        render()
                    } else launchExportPicker(prepared.first,prepared.second)
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            exportNotice = R.string.export_failed
            render()
        }
    }

    private fun showPdfPreview(observation: PdfObservation, entry: DirectoryEntry,
                               snapshot: DirectoryResult.Entries, tab: ExplorerTab<Uri>) {
        if (!allowScopedEntry(tab,snapshot,entry)) { observation.bitmap.recycle(); return }
        propertiesDialog?.dismiss()
        val pageLabel = getString(R.string.pdf_page,observation.page+1,observation.pageCount)
        val image = ImageView(this).apply {
            contentDescription = pageLabel
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(observation.bitmap)
            adjustViewBounds = true
            isSaveEnabled = false
        }
        val viewport = HorizontalScrollView(this).apply {
            isSaveEnabled = false
            addView(image,android.widget.FrameLayout.LayoutParams(-2,-2))
        }
        var enlarged = false
        val zoom = Button(this).apply {
            setText(R.string.pdf_zoom_in)
            isSaveEnabled = false
        }
        fun resizePage() {
            val available = viewport.width-viewport.paddingLeft-viewport.paddingRight
            if (available <= 0 || observation.bitmap.isRecycled) return
            val size = PdfPreviewPolicy.displayDimensions(observation.bitmap.width,
                observation.bitmap.height,available,enlarged)
            val params = image.layoutParams
            if (params.width != size.width || params.height != size.height) {
                params.width = size.width
                params.height = size.height
                image.layoutParams = params
            }
        }
        val sizeListener = View.OnLayoutChangeListener { _,left,_,right,_,oldLeft,_,oldRight,_ ->
            if (right-left != oldRight-oldLeft) resizePage()
        }
        viewport.addOnLayoutChangeListener(sizeListener)
        val pageInput = EditText(this).apply {
            hint = getString(R.string.pdf_jump_hint,observation.pageCount)
            contentDescription = hint
            isSingleLine = true
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            // Use the existing non-truncating overflow marker and validate
            // the entire supplied value, rather than silently clipping a paste.
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter { _,start,end,dest,dstart,dend ->
                EntryView.overflowReplacement(dest.length-(dend-dstart),end-start)
            })
        }
        val pageStatus = TextView(this).apply {
            isSaveEnabled = false
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val jump = Button(this).apply { setText(R.string.pdf_jump) }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
            addView(TextView(this@MainActivity).apply {
                text = pageLabel + "\n" + getString(R.string.pdf_preview_notice)
                isSaveEnabled = false
            })
            if (observation.pageCount > 1) {
                addView(pageInput)
                addView(jump)
                addView(pageStatus)
            }
            addView(zoom)
            addView(TextView(this@MainActivity).apply {
                setText(R.string.pdf_zoom_notice)
                isSaveEnabled = false
            })
            addView(viewport,LinearLayout.LayoutParams(-1,-2))
        }
        val dialog = AlertDialog.Builder(this).setTitle(R.string.preview_pdf)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(android.R.string.ok,null)
            .setNegativeButton(R.string.pdf_previous,null)
            .setNeutralButton(R.string.pdf_next,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener {
            viewport.removeOnLayoutChangeListener(sizeListener)
            image.setImageDrawable(null)
            pageInput.text?.clear()
            if (propertiesDialog === dialog) propertiesDialog = null
        }
        dialog.show()
        resizePage()
        fun currentPage(): Boolean =
            propertiesDialog === dialog && dialog.isShowing && allowScopedEntry(tab,snapshot,entry)
        zoom.setOnClickListener {
            if (!currentPage()) return@setOnClickListener
            enlarged = !enlarged
            resizePage()
            zoom.setText(if (enlarged) R.string.pdf_zoom_out else R.string.pdf_zoom_in)
            if (!enlarged) viewport.scrollTo(0,0)
        }
        fun navigate(index: Int) {
            if (index !in 0 until observation.pageCount || !currentPage()) return
            dialog.dismiss()
            preview(entry,snapshot,mode=PreviewMode.PDF,pdfPage=index,pdfApproved=observation.evidence)
        }
        pageInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?,start: Int,count: Int,after: Int) = Unit
            override fun onTextChanged(s: CharSequence?,start: Int,before: Int,count: Int) {
                pageStatus.text = ""
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        jump.setOnClickListener {
            val index = PdfPreviewPolicy.pageIndex(pageInput.text.toString(),observation.pageCount)
            if (index != null && index != observation.page) navigate(index)
            else if (currentPage()) {
                pageStatus.setText(if (index == null) R.string.pdf_jump_invalid else R.string.pdf_jump_current)
            }
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
            isEnabled = observation.page > 0
            setOnClickListener { navigate(observation.page-1) }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.apply {
            isEnabled = observation.page+1 < observation.pageCount
            setOnClickListener { navigate(observation.page+1) }
        }
    }

    private fun showImagePreview(observation: ImageObservation, jpeg: Boolean) {
        val bitmap = observation.bitmap
        propertiesDialog?.dismiss()
        val image = ImageView(this).apply {
            contentDescription = getString(R.string.preview_image)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(bitmap)
            adjustViewBounds = true
            maxHeight = dp(440)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(image, LinearLayout.LayoutParams(-1, -2))
            addView(TextView(this@MainActivity).apply {
                val details = getString(R.string.image_preview_details,
                    observation.decoderDimensions.width,observation.decoderDimensions.height,
                    bitmap.width,bitmap.height,observation.encodedBytes)
                text = getString(R.string.image_preview_notice) + "\n\n" + details +
                    if (jpeg) "\n" + getString(R.string.image_preview_orientation,
                        observation.jpegOrientation?.toString() ?: getString(R.string.metadata_unknown)) else ""
                isSaveEnabled = false
            })
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.preview_image)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(android.R.string.ok, null)
            .create()
        propertiesDialog = dialog
        dialog.setOnDismissListener {
            image.setImageDrawable(null)
            if (propertiesDialog === dialog) propertiesDialog = null
        }
        dialog.show()
    }

    private fun enterFolder(entry: DirectoryEntry, snapshot: DirectoryResult.Entries) {
        val tab = tabs.active ?: return
        if (!allowScopedSnapshot(tab,snapshot)) return
        val next = tab.trail.enter(entry, snapshot)
        if (next == null) {
            message = R.string.navigation_blocked
            render()
            return
        }
        cancelQuery()
        tabs.navigate(next)
        load()
    }

    private fun showFolderPath(expected: FolderTrail, tabId: Long) {
        val tab = tabs.active?.takeIf { it.id == tabId && it.trail === expected } ?: return
        // Ancestor navigation is also available while a listing is loading.
        // Do not require a completed snapshot for this read-only navigation.
        fun currentPath(): Boolean {
            if (!active || pickerOpen || exportLoading || exportSession.busy ||
                tabs.active !== tab || trail !== expected || tree != tab.root) return false
            if (isGrantedTree(tab.root)) return true
            cancelQuery()
            clearDeniedListing()
            message = R.string.access_denied
            render()
            return false
        }
        if (!currentPath()) return
        val names = listOf(getString(R.string.selected_root)) + expected.labels().map {
            DisplayLabel.safe(it).take(80).ifBlank { getString(R.string.unknown_name) }
        }
        val labels = names.mapIndexed { depth, name ->
            getString(if (depth == expected.depth) R.string.path_current else R.string.path_level,
                depth, name)
        }.toTypedArray()
        propertiesDialog?.dismiss()
        val snapshot = result as? DirectoryResult.Entries
        val builder = AlertDialog.Builder(this)
            .setTitle(R.string.folder_path)
            .setItems(labels,null)
            .setNegativeButton(android.R.string.cancel, null)
        if (!loading && snapshot != null) {
            builder.setNeutralButton(R.string.address_title,null)
            builder.setPositiveButton(R.string.folder_shortcuts_title,null)
        }
        val dialog = builder.create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.listView?.apply {
            isSaveEnabled = false
            setOnItemClickListener { _,_,depth,_ ->
                if (propertiesDialog !== dialog || !dialog.isShowing || !currentPath())
                    return@setOnItemClickListener
                if (depth == expected.depth) {
                    dialog.dismiss()
                    return@setOnItemClickListener
                }
                val next = expected.ancestor(depth) ?: return@setOnItemClickListener
                cancelQuery()
                tabs.navigate(next)
                result = null
                load()
            }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            if (snapshot == null || !currentPath()) return@setOnClickListener
            consumeScopedDialog(dialog,tab,snapshot) { showChildAddress(expected,tabId,snapshot) }
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            if (snapshot == null || !currentPath()) return@setOnClickListener
            consumeScopedDialog(dialog,tab,snapshot) { showFolderShortcuts(expected,tabId,snapshot) }
        }
    }

    private fun showFolderShortcuts(expected: FolderTrail, tabId: Long, snapshot: DirectoryResult.Entries) {
        val tab = tabs.active?.takeIf { it.id == tabId && it.trail === expected } ?: return
        fun current(): Boolean = allowScopedSnapshot(tab,snapshot)
        if (!current()) return
        val saved = folderShortcuts.items(tabId)
        propertiesDialog?.dismiss()
        fun validDialog(dialog: AlertDialog): Boolean =
            propertiesDialog === dialog && dialog.isShowing && current()
        val builder = AlertDialog.Builder(this).setTitle(R.string.folder_shortcuts_title)
            .setNegativeButton(android.R.string.cancel,null)
        if (saved.isEmpty()) builder.setMessage(R.string.folder_shortcuts_notice)
        else builder.setItems(saved.map { shortcut ->
            shortcut.trail.labels().joinToString(" / ") {
                DisplayLabel.safe(it).take(60).ifBlank { getString(R.string.unknown_name) }
            }
        }.toTypedArray(),null)
        if (expected.depth in 1..FolderShortcuts.MAX_DEPTH)
            builder.setPositiveButton(if (folderShortcuts.has(tabId,expected))
                R.string.folder_shortcut_remove else R.string.folder_shortcut_add,null)
        if (saved.isNotEmpty()) builder.setNeutralButton(R.string.folder_shortcut_clear,null)
        val dialog = builder.create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.listView?.isSaveEnabled = false
        dialog.listView?.setOnItemClickListener { _,_,index,_ ->
            if (!validDialog(dialog)) return@setOnItemClickListener
            val shortcut = saved.getOrNull(index) ?: return@setOnItemClickListener
            if (!folderShortcuts.contains(shortcut)) return@setOnItemClickListener
            dialog.dismiss()
            openFolderShortcut(shortcut,expected,snapshot)
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            if (!validDialog(dialog)) return@setOnClickListener
            dialog.dismiss()
            message = when (folderShortcuts.toggle(tabId,expected)) {
                FolderShortcuts.Change.ADDED -> R.string.folder_shortcut_saved
                FolderShortcuts.Change.REMOVED -> R.string.folder_shortcut_removed
                FolderShortcuts.Change.LIMIT, FolderShortcuts.Change.UNSUPPORTED -> R.string.folder_shortcut_limit
            }
            render()
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            if (!validDialog(dialog)) return@setOnClickListener
            dialog.dismiss()
            folderShortcuts.clearTab(tabId)
            message = R.string.folder_shortcuts_cleared
            render()
        }
    }

    private fun showPinnedFolders(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,saved: PinnedFolders) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        val items = saved.forRoot(tab.root.toString())
        propertiesDialog?.dismiss()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.pinned_folders_notice,items.size)
                isSaveEnabled = false
            })
        }
        lateinit var dialog: AlertDialog
        fun action(index: Int,record: PinnedFolders.Pin? = null) =
            consumeScopedDialog(dialog,tab,snapshot) { pinnedFolderAction(tab,snapshot,index,record) }
        for ((index,pin) in items.withIndex()) {
            val label = getString(R.string.pinned_folder_row,index+1,pin.label,pin.steps.size)
            content.addView(Button(this).apply {
                text = label
                setOnClickListener { action(3,pin) }
            })
            content.addView(Button(this).apply {
                text = getString(R.string.pinned_folder_remove,label)
                setOnClickListener { action(2,pin) }
            })
        }
        if (tab.trail.depth in 1..PinnedFolders.MAX_DEPTH) content.addView(Button(this).apply {
            setText(R.string.pinned_folder_save)
            setOnClickListener { action(1) }
        })
        content.addView(Button(this).apply {
            setText(R.string.pinned_folders_clear)
            setOnClickListener {
                consumePrivateDialog(dialog) { confirmForgetPinnedFolders() }
            }
        })
        dialog = AlertDialog.Builder(this).setTitle(R.string.pinned_folders_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setNegativeButton(android.R.string.cancel,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    /** Explicit private storage actions; opening never creates or persists grants.
     * Re-read the stored record at execution, not just the old dialog's row. */
    private fun pinnedFolderAction(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,
                                   action: Int,pin: PinnedFolders.Pin? = null) {
        if (action !in 0..3 || !allowScopedSnapshot(tab,snapshot)) return
        if (!folderViewGranted(tab)) {
            clearDeniedListing()
            message = R.string.access_denied
            render()
            return
        }
        val root = tab.root
        val rootIdentity = root.toString()
        selection.end()
        if (action == 3) {
            result = null
            passiveResult = null
        }
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        message = null
        render()
        try {
            task = worker.submit {
                var restored: PinnedFolders? = null
                var found: PinnedFolders.Observation? = null
                var status = R.string.pinned_folders_failed
                try {
                    synchronized(PinnedFolders) {
                        cancellation.throwIfCanceled()
                        if (!folderViewGranted(tab)) throw SecurityException("Folder scope denied")
                        val prefs = getSharedPreferences("pinned_folders_v1",MODE_PRIVATE)
                        val key = "pins"
                        val raw = prefs.getString(key,null)
                        val current = if (raw == null) PinnedFolders.empty()
                            else PinnedFolders.decode(raw) ?: throw java.io.IOException("Invalid saved folders")
                        when (action) {
                            0 -> { restored = current; status = R.string.pinned_folders_title }
                            1 -> {
                                val record = PinnedFolders.capture(rootIdentity,tab.trail)
                                    ?: throw java.io.IOException("Unsupported folder")
                                val updated = current.with(record)
                                if (updated == null) status = R.string.pinned_folders_limit
                                else if (prefs.edit().putString(key,updated.encode()).commit())
                                    status = R.string.pinned_folder_saved
                            }
                            2 -> {
                                if (pin != null && pin in current.forRoot(rootIdentity) &&
                                    prefs.edit().putString(key,current.without(pin).encode()).commit())
                                    status = R.string.pinned_folders_removed
                            }
                            3 -> {
                                if (pin == null || pin !in current.forRoot(rootIdentity))
                                    throw java.io.IOException("Saved folder unavailable")
                            }
                        }
                    }
                    if (action == 3) {
                        status = R.string.folder_shortcut_unavailable
                        val reader = SafRootReader(applicationContext)
                        val start = SystemClock.elapsedRealtime()
                        found = PinnedFolders.reobserve(rootIdentity,requireNotNull(pin),
                            { cancellation.isCanceled },{ SystemClock.elapsedRealtime()-start >= PinnedFolders.MAX_MILLIS }) {
                            parent -> reader.list(root,cancellation,parent.currentId,parent.parentId)
                        }
                    }
                } catch (_: SecurityException) { status = R.string.access_denied }
                catch (_: java.io.InterruptedIOException) { status = R.string.query_cancelled }
                catch (_: android.os.OperationCanceledException) { status = R.string.query_cancelled }
                catch (_: Exception) { }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab ||
                        (if (action == 3) result != null else result !== snapshot)) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    val observation = found
                    if (status == R.string.access_denied || !folderViewGranted(tab) ||
                        (observation != null && !observation.grantsPresent { checked ->
                            folderViewGranted(tab.copy(trail=checked))
                        })) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        render()
                    } else if (observation != null) {
                        tabs.navigate(observation.trail)
                        if (panePair() != null) load()
                        else {
                            result = observation.listing
                            recentPreviews.observeListing(tab.id,observation.trail,observation.listing)
                            render()
                        }
                    } else if (restored != null && action == 0) {
                        render()
                        showPinnedFolders(tab,snapshot,requireNotNull(restored))
                    } else {
                        message = status
                        render()
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            message = R.string.pinned_folders_failed
            render()
        }
    }

    private fun openFolderShortcut(shortcut: FolderShortcuts.Shortcut, expected: FolderTrail,
                                   snapshot: DirectoryResult.Entries) {
        val tab = tabs.active?.takeIf { it.id == shortcut.tabId && it.trail === expected } ?: return
        if (!allowScopedSnapshot(tab,snapshot) || !folderShortcuts.contains(shortcut)) return
        val selected = tab.root
        val tabId = tab.id
        selection.end()
        passiveResult = null
        // A shortcut reobserves shared ancestry. Neither a failed nor a cancelled
        // reobservation may reactivate the old directory snapshot.
        result = null
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        message = null
        render()
        try {
            task = worker.submit {
                var failure = R.string.folder_shortcut_unavailable
                val observed = try {
                    val reader = SafRootReader(applicationContext)
                    val start = SystemClock.elapsedRealtime()
                    val fresh = FolderShortcuts.reobserve(shortcut,{ cancellation.isCanceled },
                        { SystemClock.elapsedRealtime()-start >= FolderShortcuts.MAX_MILLIS }) { parent ->
                        reader.list(selected,cancellation,parent.currentId,parent.parentId)
                    }
                    cancellation.throwIfCanceled()
                    if (!isGrantedTree(selected)) throw SecurityException("Shortcut scope denied")
                    fresh
                } catch (_: java.io.InterruptedIOException) {
                    failure = R.string.query_cancelled
                    null
                } catch (_: android.os.OperationCanceledException) {
                    failure = R.string.query_cancelled
                    null
                } catch (_: SecurityException) {
                    failure = R.string.access_denied
                    null
                } catch (_: java.io.IOException) { null }
                catch (_: RuntimeException) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active?.id != tabId ||
                        tree != selected || trail !== expected || result != null ||
                        !folderShortcuts.contains(shortcut)) return@runOnUiThread
                    signal = null
                    task = null
                    loading = false
                    if (!isGrantedTree(selected)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        render()
                    } else if (observed != null) {
                        tabs.navigate(observed)
                        result = null
                        load()
                    } else {
                        if (failure == R.string.access_denied) clearDeniedListing()
                        else if (failure != R.string.query_cancelled) folderShortcuts.remove(shortcut)
                        message = failure
                        render()
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            message = R.string.provider_unavailable
            render()
        }
    }

    private fun showChildAddress(expected: FolderTrail, tabId: Long, snapshot: DirectoryResult.Entries) {
        val tab = tabs.active?.takeIf { it.id == tabId && it.trail === expected } ?: return
        if (!allowScopedSnapshot(tab,snapshot)) return
        propertiesDialog?.dismiss()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12),dp(8),dp(12),dp(8))
        }
        content.addView(TextView(this).apply { setText(R.string.address_notice) })
        val input = EditText(this).apply {
            hint = getString(R.string.address_input)
            contentDescription = getString(R.string.address_input)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = true
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters = arrayOf(InputFilter { _,start,end,dest,dstart,dend ->
                FolderAddress.pathOverflowReplacement(dest.length-(dend-dstart),end-start)
            })
        }
        val status = TextView(this).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            isSaveEnabled = false
        }
        content.addView(input)
        content.addView(status)
        val dialog = AlertDialog.Builder(this).setTitle(R.string.address_title)
            .setView(content).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.address_open,null).create()
        propertiesDialog = dialog
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { status.text = "" }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        dialog.setOnDismissListener {
            input.text?.clear()
            if (propertiesDialog === dialog) propertiesDialog = null
        }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (propertiesDialog !== dialog || !dialog.isShowing ||
                !allowScopedSnapshot(tab,snapshot)) return@setOnClickListener
            val address = input.text.toString()
            val segments = FolderAddress.segments(address)
            if (segments == null) {
                status.setText(R.string.address_invalid)
                return@setOnClickListener
            }
            when (val first = FolderAddress.resolve(expected,snapshot,segments.first())) {
                is FolderAddress.Result.Found -> {
                    dialog.dismiss()
                    openChildAddress(tab,snapshot,address)
                }
                is FolderAddress.Result.Rejected -> status.setText(addressFailure(first))
            }
        }
    }

    private fun addressFailure(reason: FolderAddress.Result.Rejected): Int = when (reason) {
        FolderAddress.Result.Rejected.INVALID_NAME -> R.string.address_invalid
        FolderAddress.Result.Rejected.INCOMPLETE -> R.string.address_incomplete
        FolderAddress.Result.Rejected.AMBIGUOUS -> R.string.address_ambiguous
        FolderAddress.Result.Rejected.NOT_FOUND -> R.string.address_not_found
        FolderAddress.Result.Rejected.BLOCKED -> R.string.navigation_blocked
    }

    private fun openChildAddress(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,address: String) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        val root = tab.root
        selection.end()
        passiveResult = null
        result = null
        val token = epoch.begin()
        val cancellation = CancellationSignal()
        signal = cancellation
        loading = true
        message = null
        render()
        try {
            task = worker.submit {
                var failure = R.string.provider_unavailable
                val resolved = try {
                    val reader = SafRootReader(applicationContext)
                    val start = SystemClock.elapsedRealtime()
                    when (val found = FolderAddress.resolvePath(tab.trail,snapshot,address,
                        { cancellation.isCanceled },{ SystemClock.elapsedRealtime()-start >= FolderAddress.MAX_MILLIS }) {
                        parent -> reader.list(root,cancellation,parent.currentId,parent.parentId)
                    }) {
                        is FolderAddress.PathResult.Found -> found
                        is FolderAddress.PathResult.Rejected -> {
                            failure = addressFailure(found.reason)
                            null
                        }
                    }
                } catch (_: SecurityException) {
                    failure = R.string.access_denied
                    null
                } catch (_: java.io.InterruptedIOException) {
                    failure = R.string.query_cancelled
                    null
                } catch (_: android.os.OperationCanceledException) {
                    failure = R.string.query_cancelled
                    null
                } catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || result != null)
                        return@runOnUiThread
                    loading = false
                    signal = null
                    task = null
                    val grantsPresent = if (resolved == null) folderViewGranted(tab)
                        else resolved.grantsPresent(tab.trail) { checked ->
                            folderViewGranted(tab.copy(trail=checked))
                        }
                    if (failure == R.string.access_denied || !grantsPresent) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        render()
                    } else if (resolved != null) {
                        tabs.navigate(resolved.trail)
                        if (panePair() != null) load()
                        else {
                            result = resolved.listing
                            recentPreviews.observeListing(tab.id,resolved.trail,resolved.listing)
                            render()
                        }
                    } else {
                        // Never reactivate the old snapshot or move to a partial path.
                        message = failure
                        render()
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            message = R.string.provider_unavailable
            render()
        }
    }

    private fun cancelCurrentRead() {
        if (!loading || !active) return
        if (recoveryLoading) exportNotice = R.string.recovery_failed
        else if (exportLoading) exportNotice = R.string.export_interrupted
        cancelQuery()
        // A preview can retain the observed listing, but an interrupted listing
        // has no complete current snapshot. Never dispatch a cancelled result.
        message = R.string.read_cancelled
        render()
    }

    private fun goBack() {
        if (pickerOpen || exportSession.busy) return
        if (exportLoading) { cancelCurrentRead(); return }
        val current = result
        if (current is DirectoryResult.Entries && selection.active(current)) {
            selection.end()
            render()
            return
        }
        val parent = trail.up()
        if (parent == null) closeTree() else {
            cancelQuery()
            tabs.navigate(parent)
            result = null
            if (active) load() else render()
        }
    }

    private fun closeTree() {
        if (pickerOpen || exportLoading || exportSession.busy) return
        cancelQuery()
        tabs.active?.id?.let { id ->
            if (copyClipboard?.tabId == id) copyClipboard = null
            folderShortcuts.clearTab(id); recentPreviews.clearTab(id); tabs.close(id)
        }
        result = null
        message = null
        folderPickerNotice = null
        if (active && tree != null) load() else render()
    }

    private fun showRedactedDiagnostics() {
        if (!active || explorerGate.locked || loading || pickerOpen || exportSession.busy ||
            recoveryCheckSession.busy || propertiesDialog != null) return
        val report = diagnostics.preview(RedactedDiagnostics.State(
            RedactedDiagnostics.listing(result),!screenCaptureAllowed,recentPreviews.enabled,
            if (message != null || folderPickerNotice != null || exportNotice != null)
                RedactedDiagnostics.Notice.PRESENT else RedactedDiagnostics.Notice.NONE))
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.diagnostics_title)
            .setMessage(getString(R.string.diagnostics_notice)+"\n\n"+report.text)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.diagnostics_share,null)
            .create()
        propertiesDialog = dialog
        dialog.setOnDismissListener {
            if (propertiesDialog === dialog) {
                propertiesDialog = null
                diagnostics.clear()
            }
        }
        dialog.show()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            if (!active || explorerGate.locked || loading || pickerOpen || exportSession.busy ||
                recoveryCheckSession.busy || propertiesDialog !== dialog || !dialog.isShowing) return@setOnClickListener
            val text = diagnostics.approve(report) ?: return@setOnClickListener
            consumePrivateDialog(dialog) {
                try {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT,text)
                    },getString(R.string.diagnostics_share)))
                } catch (_: RuntimeException) {
                    folderPickerNotice = R.string.diagnostics_share_unavailable
                    render()
                }
            }
        }
    }

    /** Clear the live navigation workspace, not documents or private recovery data. */
    private fun confirmClearWorkspace() {
        if (!active || loading || pickerOpen || exportSession.busy) return
        val expected = tabs.tabs
        val activeTab = tabs.active ?: return
        if (expected.isEmpty()) return
        propertiesDialog?.dismiss()
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.workspace_clear_title)
            .setMessage(getString(R.string.workspace_clear_confirm,expected.size))
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.workspace_clear_title,null)
            .create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            consumePrivateDialog(dialog) {
                val current = tabs.tabs
                if (tabs.active !== activeTab || current.size != expected.size ||
                    current.indices.any { current[it] !== expected[it] }) return@consumePrivateDialog
                cancelQuery()
                folderShortcuts.clear()
                recentPreviews.endSession()
                copyClipboard = null
                tabs.clear()
                panes.setEnabled(false,null,emptyList())
                result = null
                message = null
                folderPickerNotice = R.string.workspace_cleared
                render()
            }
        }
    }

    /** Inspect the current tabs' root grants before reusing cached UI state.
     * Do not query providers or allow a denied tab's derived view to survive. */
    private fun workspaceViewsGranted(): Boolean {
        val denied = tabs.tabs.filterNot { listingGrantsPresent(it.root,it.trail) }
        if (denied.isEmpty()) return true
        for (tab in denied) {
            folderShortcuts.clearTab(tab.id)
            recentPreviews.clearTab(tab.id)
            tabs.clearDeniedFilters(tab)
        }
        passiveResult = null
        selection.end()
        if (denied.any { it.id == tabs.active?.id }) {
            result = null
            message = R.string.access_denied
        }
        return false
    }

    /** Explicit persistence of nonsecret view settings, not saved locations. */
    /** Folder preferences are not locators or grants. Recheck the exact
     * current root, parent and folder permission before reading/applying. */
    private fun folderViewGranted(tab: ExplorerTab<Uri>): Boolean =
        listingGrantsPresent(tab.root,tab.trail)

    private fun showFolderViewSettings(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        if (!folderViewGranted(tab)) {
            clearDeniedListing()
            message = R.string.access_denied
            render()
            return
        }
        propertiesDialog?.dismiss()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16),dp(12),dp(16),dp(12))
        }
        content.addView(TextView(this).apply {
            text = getString(R.string.folder_views_notice,orderLabel(tab.order),filterLabel(tab.type))
            isSaveEnabled = false
        })
        lateinit var dialog: AlertDialog
        val choices = listOf(R.string.folder_views_save,R.string.folder_views_apply,
            R.string.folder_views_forget,R.string.folder_views_clear_all)
        choices.forEachIndexed { action,label ->
            content.addView(Button(this).apply {
                setText(label)
                setOnClickListener {
                    consumeScopedDialog(dialog,tab,snapshot) {
                        if (action == 3) {
                            val confirm = AlertDialog.Builder(this@MainActivity)
                                .setTitle(R.string.folder_views_clear_all)
                                .setMessage(R.string.folder_views_clear_confirm)
                                .setNegativeButton(android.R.string.cancel,null)
                                .setPositiveButton(R.string.folder_views_clear_all,null).create()
                            propertiesDialog = confirm
                            confirm.setOnDismissListener { if (propertiesDialog === confirm) propertiesDialog = null }
                            confirm.show()
                            confirm.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                                consumeScopedDialog(confirm,tab,snapshot) { folderViewAction(tab,snapshot,action) }
                            }
                        } else folderViewAction(tab,snapshot,action)
                    }
                }
            })
        }
        dialog = AlertDialog.Builder(this).setTitle(R.string.folder_views_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setNegativeButton(android.R.string.cancel,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun folderViewAction(tab: ExplorerTab<Uri>,snapshot: DirectoryResult.Entries,action: Int) {
        if (action !in 0..3 || !allowScopedSnapshot(tab,snapshot)) return
        if (!folderViewGranted(tab)) {
            clearDeniedListing()
            message = R.string.access_denied
            render()
            return
        }
        selection.end()
        val token = epoch.begin()
        loading = true
        folderPickerNotice = null
        render()
        try {
            task = worker.submit {
                var restored: WorkspaceViewPreset.View? = null
                val status = try {
                    synchronized(FolderViewSettings) {
                        if (Thread.currentThread().isInterrupted || !folderViewGranted(tab))
                            throw SecurityException("Folder settings scope revoked")
                        val prefs = getSharedPreferences("workspace_views_v1",MODE_PRIVATE)
                        val key = "folder_views"
                        if (action == 3) {
                            if (prefs.edit().remove(key).commit()) R.string.workspace_views_forgotten
                            else R.string.workspace_views_failed
                        } else {
                            val identity = FolderViewSettings.identity(tab.root.toString(),tab.trail)
                            val raw = prefs.getString(key,null)
                            val saved = if (raw == null) FolderViewSettings.empty()
                                else FolderViewSettings.decode(raw) ?: throw java.io.IOException("Invalid folder preferences")
                            when (action) {
                                0 -> {
                                    val next = saved.with(identity,WorkspaceViewPreset.View(tab.order,tab.type))
                                    if (next == null) R.string.folder_views_limit
                                    else if (prefs.edit().putString(key,next.encode()).commit()) R.string.workspace_views_saved
                                    else R.string.workspace_views_failed
                                }
                                1 -> {
                                    restored = saved.get(identity)
                                    if (restored == null) R.string.workspace_views_missing else R.string.workspace_views_applied
                                }
                                2 -> {
                                    val next = saved.without(identity)
                                    if (prefs.edit().putString(key,next.encode()).commit()) R.string.workspace_views_forgotten
                                    else R.string.workspace_views_failed
                                }
                                else -> R.string.workspace_views_failed
                            }
                        }
                    }
                } catch (_: SecurityException) { R.string.access_denied }
                catch (_: Exception) { R.string.workspace_views_failed }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token) || tabs.active !== tab || result !== snapshot) return@runOnUiThread
                    task = null
                    loading = false
                    if (status == R.string.access_denied || !folderViewGranted(tab)) {
                        clearDeniedListing()
                        message = R.string.access_denied
                        render()
                        return@runOnUiThread
                    }
                    val view = restored
                    if (status == R.string.workspace_views_applied && view != null &&
                        tabs.applyFolderView(tab,view)) {
                        finishWorkspaceViewApply()
                        return@runOnUiThread
                    }
                    folderPickerNotice = status
                    render()
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            folderPickerNotice = R.string.workspace_views_failed
            render()
        }
    }

    private fun showWorkspaceViews() {
        if (!active || loading || pickerOpen || exportSession.busy) return
        propertiesDialog?.dismiss()
        val expected = tabs.tabs
        val expectedActive = tabs.active
        val options = arrayOf(getString(R.string.workspace_views_save),
            getString(R.string.workspace_views_apply),getString(R.string.workspace_views_forget),
            getString(R.string.workspace_views_export),getString(R.string.workspace_roots_save),
            getString(R.string.workspace_roots_apply),getString(R.string.pinned_folders_clear))
        lateinit var dialog: AlertDialog
        dialog = AlertDialog.Builder(this)
            .setTitle(R.string.workspace_views_title)
            .setItems(options) { _,index ->
                consumePrivateDialog(dialog) {
                    val current = tabs.tabs
                    if (tabs.active !== expectedActive || current.size != expected.size ||
                        current.indices.any { current[it] !== expected[it] }) return@consumePrivateDialog
                    if (index !in 0..6) return@consumePrivateDialog
                    when (index) {
                        3 -> exportWorkspaceViews(expected)
                        6 -> confirmForgetPinnedFolders()
                        else -> workspaceViews(index,expected)
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel,null)
            .create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
    }

    private fun exportWorkspaceViews(expected: List<ExplorerTab<Uri>>) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        if (expected.isEmpty() || !workspaceViewsGranted()) {
            folderPickerNotice = R.string.workspace_views_open
            render()
            return
        }
        val preset = WorkspaceViewPreset.capture(expected) ?: return
        val bytes = preset.encode().toByteArray(Charsets.US_ASCII)
        preparePrivateTextExport(WorkspaceViewPreset.FILE_NAME,WorkspaceViewPreset.MIME,
            bytes.size.toLong(),WorkspaceViewPreset.MAX_CHARS.toLong()) { java.io.ByteArrayInputStream(bytes) }
    }

    private fun orderLabel(kind: EntryOrder): String = getString(when (kind) {
        EntryOrder.NAME_ASC -> R.string.sort_name_asc
        EntryOrder.NAME_DESC -> R.string.sort_name_desc
        EntryOrder.SIZE_DESC -> R.string.sort_size_desc
        EntryOrder.MODIFIED_DESC -> R.string.sort_modified_desc
        EntryOrder.SIZE_ASC -> R.string.sort_size_asc
        EntryOrder.MODIFIED_ASC -> R.string.sort_modified_asc
    })

    private fun filterLabel(kind: EntryFilter): String = getString(when (kind) {
        EntryFilter.ALL -> R.string.filter_all
        EntryFilter.FOLDERS -> R.string.filter_folders
        EntryFilter.FILES -> R.string.filter_files
        EntryFilter.IMAGE -> R.string.storage_image
        EntryFilter.VIDEO -> R.string.storage_video
        EntryFilter.AUDIO -> R.string.storage_audio
        EntryFilter.ARCHIVE -> R.string.storage_archive
        EntryFilter.DOCUMENT -> R.string.storage_document
        EntryFilter.APPLICATION -> R.string.storage_application
        EntryFilter.OTHER -> R.string.storage_other
        EntryFilter.UNKNOWN -> R.string.filter_unknown
    })

    /** Preview imported preferences only; never resolve a document reference or save automatically. */
    private fun showImportedWorkspacePreset(preset: WorkspaceViewPreset, tab: ExplorerTab<Uri>,
                                            snapshot: DirectoryResult.Entries) {
        if (!allowScopedSnapshot(tab,snapshot)) return
        val expected = tabs.tabs
        propertiesDialog?.dismiss()
        val description = getString(R.string.workspace_views_import_notice,preset.views.size) + "\n\n" +
            preset.views.mapIndexed { i, view ->
                getString(R.string.workspace_views_import_row,i+1,orderLabel(view.order),filterLabel(view.type))
            }.joinToString("\n")
        val dialog = AlertDialog.Builder(this).setTitle(R.string.workspace_views_import)
            .setMessage(description)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.workspace_views_apply,null).create()
        propertiesDialog = dialog
        dialog.setOnDismissListener { if (propertiesDialog === dialog) propertiesDialog = null }
        dialog.show()
        val apply = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        apply.isEnabled = expected.size == preset.views.size
        apply.setOnClickListener {
            consumeScopedDialog(dialog,tab,snapshot) {
                if (!workspaceViewsGranted() || !tabs.applyViewPreset(expected,preset)) {
                    folderPickerNotice = R.string.workspace_views_open
                    render()
                } else finishWorkspaceViewApply()
            }
        }
    }

    private fun finishWorkspaceViewApply() {
        selection.end()
        passiveResult = null
        folderPickerNotice = R.string.workspace_views_applied
        if (panePair() != null) load() else render()
    }

    /** App-private metadata removal must remain available without any SAF grant. */
    private fun confirmForgetPinnedFolders() {
        if (!active || loading || pickerOpen || exportSession.busy) return
        propertiesDialog?.dismiss()
        val confirm = AlertDialog.Builder(this)
            .setTitle(R.string.pinned_folders_clear)
            .setMessage(R.string.pinned_folders_clear_confirm)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.pinned_folders_clear,null).create()
        propertiesDialog = confirm
        confirm.setOnDismissListener { if (propertiesDialog === confirm) propertiesDialog = null }
        confirm.show()
        confirm.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            consumePrivateDialog(confirm) { workspaceViews(6,tabs.tabs) }
        }
    }

    private fun workspaceViews(action: Int, expected: List<ExplorerTab<Uri>>) {
        if (!active || loading || pickerOpen || exportSession.busy) return
        if (action !in 0..6 || action == 3) return
        if (action != 2 && action != 6 && (expected.isEmpty() || !workspaceViewsGranted())) {
            folderPickerNotice = R.string.workspace_views_open
            render()
            return
        }
        val captured = if (action == 0) WorkspaceViewPreset.capture(expected) ?: return else null
        val rootCaptured = if (action == 4) RootViewPreset.capture(expected,Uri::toString) else null
        if (action == 4 && rootCaptured == null) {
            folderPickerNotice = R.string.workspace_roots_mismatch
            render()
            return
        }
        val token = epoch.begin()
        loading = true
        folderPickerNotice = null
        render()
        try {
            task = worker.submit {
                var restored: WorkspaceViewPreset? = null
                val status = try {
                    val preferences = getSharedPreferences("workspace_views_v1",MODE_PRIVATE)
                    // Serialize all view mutations with folder-view operations.
                    // A cancelled queued operation must not write preferences.
                    synchronized(FolderViewSettings) {
                    if (Thread.currentThread().isInterrupted)
                        throw java.io.InterruptedIOException("View preferences cancelled")
                    when (action) {
                        6 -> synchronized(PinnedFolders) {
                            if (Thread.currentThread().isInterrupted)
                                throw java.io.InterruptedIOException("Saved folder cleanup cancelled")
                            val pins = getSharedPreferences("pinned_folders_v1",MODE_PRIVATE)
                            if (pins.edit().remove("pins").commit()) R.string.pinned_folders_removed
                            else R.string.pinned_folders_failed
                        }
                        0 -> if (preferences.edit().putString("preset",requireNotNull(captured).encode()).commit())
                            R.string.workspace_views_saved else R.string.workspace_views_failed
                        1 -> {
                            restored = WorkspaceViewPreset.readStored(preferences.getString("preset",null))
                            if (restored == null) R.string.workspace_views_missing
                            else R.string.workspace_views_applied
                        }
                        2 -> {
                            if (preferences.edit().remove("preset").remove("root_preset").remove("folder_views").commit())
                                R.string.workspace_views_forgotten else R.string.workspace_views_failed
                        }
                        4 -> if (preferences.edit().putString("root_preset",requireNotNull(rootCaptured).encode()).commit())
                            R.string.workspace_roots_saved else R.string.workspace_views_failed
                        5 -> {
                            val stored = RootViewPreset.readStored(preferences.getString("root_preset",null))
                            restored = stored?.match(expected,Uri::toString)
                            if (stored == null) R.string.workspace_views_missing
                            else if (restored == null) R.string.workspace_roots_mismatch
                            else R.string.workspace_views_applied
                        }
                        else -> R.string.workspace_views_failed
                    }
                    }
                } catch (_: Exception) {
                    if (action == 6) R.string.pinned_folders_failed else R.string.workspace_views_failed
                }
                runOnUiThread {
                    if (!active || !epoch.isCurrent(token)) return@runOnUiThread
                    task = null
                    loading = false
                    // Check even on missing/failed settings or a completed save/forget:
                    // the worker may have outlived an observed grant.
                    val granted = workspaceViewsGranted()
                    val current = tabs.tabs
                    if (status == R.string.workspace_views_applied) {
                        val preset = requireNotNull(restored)
                        if (!granted || current.size != expected.size ||
                            current.indices.any { current[it] !== expected[it] } ||
                            !tabs.applyViewPreset(expected,preset)) {
                            folderPickerNotice = R.string.workspace_views_open
                        } else {
                            finishWorkspaceViewApply()
                            return@runOnUiThread
                        }
                    } else folderPickerNotice = status
                    render()
                }
            }
        } catch (_: RejectedExecutionException) {
            cancelQuery()
            folderPickerNotice = if (action == 6) R.string.pinned_folders_failed else R.string.workspace_views_failed
            render()
        }
    }

    private fun togglePanes() {
        if (!active || pickerOpen || exportLoading || exportSession.busy || tabs.tabs.size < 2) return
        cancelQuery()
        panes.setEnabled(!panes.enabled, tabs.active?.id, tabs.tabs.map { it.id })
        result = null
        message = null
        load()
    }

    private fun switchTab(id: Long) {
        if (!active || pickerOpen || exportLoading || exportSession.busy ||
            tabs.active?.id == id || tabs.tabs.none { it.id == id }) return
        cancelQuery()
        if (!tabs.switch(id)) return
        result = null
        message = null
        folderPickerNotice = null
        load()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // No global clipboard interception or destructive shortcuts.
        if (active && !loading && !pickerOpen && !exportSession.busy &&
            propertiesDialog == null && event.repeatCount == 0 && event.hasNoModifiers()) {
            if (keyCode == KeyEvent.KEYCODE_F6) {
                val peer = tabs.active?.id?.let { panePair()?.other(it) }
                if (peer != null) { switchTab(peer); return true }
            }
            if (keyCode == KeyEvent.KEYCODE_ESCAPE && currentFocus !is EditText) {
                val listing = result
                if (listing is DirectoryResult.Entries && selection.active(listing)) {
                    selection.end()
                    render()
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    @SuppressLint("GestureBackNavigation")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (Build.VERSION.SDK_INT < 33 && tree != null) goBack()
        else super.onBackPressed()
    }

    private fun updateBackCallback() {
        removeBackCallback?.invoke()
        removeBackCallback = null
        if (Build.VERSION.SDK_INT >= 33 && tree != null) {
            val dispatcher = onBackInvokedDispatcher
            val callback = android.window.OnBackInvokedCallback { goBack() }
            dispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            removeBackCallback = { dispatcher.unregisterOnBackInvokedCallback(callback) }
        }
    }

    override fun onDestroy() {
        active = false
        explorerGate.abandon()
        stopVolumeObservation()
        copyClipboard = null
        pickerRequestCodes.clear()
        exportSession.clear()
        recoveryCheckSession.clear()
        cancelQuery()
        folderShortcuts.clear()
        recentPreviews.endSession()
        tabs.clear()
        result = null
        worker.shutdownNow()
        cancellationWorker.shutdown()
        removeBackCallback?.invoke()
        removeBackCallback = null
        super.onDestroy()
    }

    private fun failureText(reason: ListingFailure): Int = when (reason) {
        ListingFailure.DENIED -> R.string.access_denied
        ListingFailure.CANCELLED -> R.string.query_cancelled
        ListingFailure.UNAVAILABLE -> R.string.provider_unavailable
        ListingFailure.INVALID_PROVIDER_DATA -> R.string.provider_invalid
    }

    private var renderIdentity: Any? = null

    private fun renderLockedExplorer() {
        val identity = Any()
        renderIdentity = identity
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(backgroundColor)
            setPadding(dp(24),dp(24),dp(24),dp(24))
        }
        column.addView(text(getString(R.string.app_name),28f,foregroundColor,true))
        column.addView(text(getString(R.string.explorer_locked),20f,foregroundColor,true))
        column.addView(text(getString(R.string.explorer_unlock_description),14f,muted))
        lockNotice?.let { column.addView(text(getString(it),14f,muted)) }
        column.addView(Button(this).apply {
            setText(R.string.explorer_unlock_title)
            isEnabled = active && !explorerGate.awaiting
            setOnClickListener {
                if (renderIdentity === identity && active && explorerGate.locked) unlockExplorer()
            }
        })
        val scroll = ScrollView(this).apply { addView(column) }
        scroll.setOnApplyWindowInsetsListener { view,insets ->
            if (Build.VERSION.SDK_INT >= 30) {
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
        updateBackCallback()
    }

    private fun render() {
        if (explorerGate.locked) {
            protectScreen()
            renderLockedExplorer()
            return
        }
        // Discard stale folder snapshots, including the passive pane, on
        // every render. Do not query provider topology on the UI thread.
        val currentTab = tabs.active
        if (result is DirectoryResult.Entries && currentTab != null &&
            !listingGrantsPresent(currentTab.root,currentTab.trail)) {
            clearDeniedListing()
            result = DirectoryResult.Failure(ListingFailure.DENIED)
            message = R.string.access_denied
        }
        passiveResult?.let { read ->
            if (read.listing is DirectoryResult.Entries &&
                !listingGrantsPresent(read.tab.root,read.tab.trail)) {
                folderShortcuts.clearTab(read.tab.id)
                recentPreviews.clearTab(read.tab.id)
                tabs.clearDeniedFilters(read.tab)?.let {
                    passiveResult = PaneObservation(it,DirectoryResult.Failure(ListingFailure.DENIED))
                } ?: run { passiveResult = null }
            }
        }
        val identity = Any()
        renderIdentity = identity
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(backgroundColor)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        column.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left + dp(16), bars.top + dp(12),
                    bars.right + dp(16), bars.bottom + dp(12))
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft + dp(16), insets.systemWindowInsetTop + dp(12),
                    insets.systemWindowInsetRight + dp(16), insets.systemWindowInsetBottom + dp(12))
            }
            insets
        }
        column.addView(text(getString(R.string.app_name), 28f, foregroundColor, true))
        column.addView(text(getString(R.string.tagline), 12f, accent, true))
        column.addView(text(getString(R.string.read_only_notice), 14f, muted).apply {
            setPadding(0, dp(8), 0, dp(8))
        })
        fun button(label: Int, enabled: Boolean = true, action: () -> Unit) = Button(this).apply {
            text = getString(label)
            isEnabled = enabled
            setOnClickListener { if (renderIdentity === identity) action() }
        }
        folderPickerNotice?.let { notice ->
            column.addView(text(getString(notice), 14f, muted).apply {
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            })
        }
        exportNotice?.let { notice ->
            column.addView(text(getString(notice), 14f, muted).apply {
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            })
        }
        val navigationEnabled = active && !pickerOpen && !exportLoading && !exportSession.busy
        val openTabs = tabs.tabs
        val pair = panePair()
        if (openTabs.isNotEmpty()) {
            val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            var activeButton: Button? = null
            for ((index, tab) in openTabs.withIndex()) {
                val label = tab.trail.currentName?.let(DisplayLabel::safe)?.take(40)
                    ?.ifBlank { null } ?: getString(R.string.selected_root)
                tabRow.addView(Button(this).apply {
                    text = getString(R.string.tab_label, index + 1, label)
                    isSelected = tab.id == tabs.active?.id
                    isEnabled = navigationEnabled && !isSelected
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    contentDescription = getString(if (isSelected) R.string.tab_active else R.string.tab_label,
                        index + 1, label)
                    setOnClickListener { if (renderIdentity === identity) switchTab(tab.id) }
                    if (isSelected) activeButton = this
                })
            }
            column.addView(HorizontalScrollView(this).apply {
                isFillViewport = false
                addView(tabRow)
                val scroll = this
                post { activeButton?.let { scroll.scrollTo(it.left, 0) } }
            }, LinearLayout.LayoutParams(-1, -2))
        }
        val pickerRow = LinearLayout(this)
        pickerRow.addView(button(R.string.select_folder, navigationEnabled) { pick() },
            LinearLayout.LayoutParams(0, -2, 1f))
        pickerRow.addView(button(R.string.new_tab, navigationEnabled && tabs.canOpen) { pick(newTab = true) },
            LinearLayout.LayoutParams(0, -2, 1f))
        column.addView(pickerRow)
        column.addView(button(R.string.volume_title,navigationEnabled && !loading) { showStorageVolumes() })
        column.addView(button(R.string.persisted_tree_title,navigationEnabled && !loading) { showPersistedTrees() })
        column.addView(button(R.string.selected_media_title,navigationEnabled && !loading) {
            startActivity(Intent(this,SelectedMediaActivity::class.java))
        })
        column.addView(button(R.string.workspace_views_title,navigationEnabled && !loading) {
            showWorkspaceViews()
        })
        column.addView(button(R.string.diagnostics_title,navigationEnabled && !loading &&
            !recoveryCheckSession.busy) { showRedactedDiagnostics() })
        column.addView(button(R.string.explorer_lock_title,navigationEnabled && !loading &&
            !recoveryCheckSession.busy) { lockExplorer() })
        column.addView(button(if (screenCaptureAllowed) R.string.screen_capture_protect
            else R.string.screen_capture_allow,navigationEnabled && !loading) { changeScreenCapture() })
        column.addView(button(R.string.connect_title,navigationEnabled && !loading &&
            !previewLoading && !scanLoading && !externalLoading && !recoveryLoading) {
            startActivity(Intent(this,ConnectActivity::class.java))
        })
        column.addView(button(R.string.profile_recovery_title,navigationEnabled && !loading &&
            !previewLoading && !scanLoading && !externalLoading && !recoveryLoading) {
            startActivity(Intent(this,ProfileRecoveryActivity::class.java))
        })
        column.addView(button(R.string.vault_inspect_title,navigationEnabled && !loading &&
            !previewLoading && !scanLoading && !externalLoading && !recoveryLoading) {
            startActivity(Intent(this,VaultInspectionActivity::class.java))
        })
        column.addView(button(R.string.compare_title,navigationEnabled && !loading &&
            !previewLoading && !scanLoading && !externalLoading && !recoveryLoading) {
            startActivity(Intent(this,DocumentComparisonActivity::class.java))
        })
        column.addView(button(R.string.template_title, active && !loading && !pickerOpen && !exportSession.busy) { showNewTextTemplate() })
        column.addView(button(R.string.recovery_title, active && !loading && !pickerOpen && !exportSession.busy) { manageRecovery() })
        val batch = batchPublication
        val batchTab = tabs.active
        val batchListing = result as? DirectoryResult.Entries
        if (batch != null && batchTab != null && batchTab.id == batch.tabId &&
            batchListing != null && batch.saves.matches(batchListing)) {
            column.addView(button(R.string.batch_save_review,active && !loading && !pickerOpen &&
                !exportSession.busy) { showBatchPublication(batchTab,batchListing,batch) })
        }
        column.addView(button(R.string.preview_cleanup_title, active && !loading && !pickerOpen && !exportSession.busy) {
            confirmClearPreviewFiles()
        })
        if (tree == null && loading && active) {
            column.addView(button(R.string.cancel_read) { cancelCurrentRead() })
        }
        if (tree != null) {
            val actions = LinearLayout(this)
            actions.addView(button(R.string.refresh, !loading && active) { load() },
                LinearLayout.LayoutParams(0, -2, 1f))
            actions.addView(button(R.string.close_tab, !pickerOpen && !exportLoading && !exportSession.busy) { closeTree() },
                LinearLayout.LayoutParams(0, -2, 1f))
            if (openTabs.size >= 2) {
                actions.addView(button(if (pair == null) R.string.split_open else R.string.split_close,
                    navigationEnabled) { togglePanes() }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            column.addView(actions)
            column.addView(button(R.string.workspace_clear_title,navigationEnabled && !loading) {
                confirmClearWorkspace()
            })
            if (loading && active) {
                column.addView(button(R.string.cancel_read) { cancelCurrentRead() })
            }
            if (trail.depth > 0) {
                column.addView(button(R.string.parent_folder) { goBack() })
            }
            val currentTab = tabs.active
            if (currentTab != null) {
                val name = currentTab.trail.currentName?.let(DisplayLabel::safe)?.ifBlank { null }
                column.addView(Button(this).apply {
                    text = getString(R.string.path_button, name ?: getString(R.string.selected_root))
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    isEnabled = navigationEnabled
                    setOnClickListener {
                        if (renderIdentity === identity) showFolderPath(currentTab.trail, currentTab.id)
                    }
                })
            }
        }
        val listing = result
        val recentTab = tabs.active
        if (recentTab != null && listing is DirectoryResult.Entries) {
            column.addView(button(R.string.folder_views_title,active && !loading && !pickerOpen &&
                !exportSession.busy) { showFolderViewSettings(recentTab,listing) })
            column.addView(button(R.string.pinned_folders_title,active && !loading && !pickerOpen &&
                !exportSession.busy) { pinnedFolderAction(recentTab,listing,0) })
            val copied = clipboardAvailable()
            if (copied != null) {
                column.addView(text(getString(R.string.clipboard_item,DisplayLabel.safe(copied.entry.displayName).take(240)),14f,muted))
                val clipboardRow = LinearLayout(this)
                val enabled = active && !loading && !pickerOpen && !exportSession.busy
                clipboardRow.addView(button(R.string.clipboard_paste,enabled) {
                    confirmClipboardPaste(recentTab,listing,copied)
                },LinearLayout.LayoutParams(0,-2,1f))
                clipboardRow.addView(button(R.string.clipboard_clear,enabled) {
                    copyClipboard = null
                    message = null
                    render()
                },LinearLayout.LayoutParams(0,-2,1f))
                column.addView(clipboardRow)
            }
            column.addView(button(R.string.tree_search_title,active && !loading && !pickerOpen &&
                !exportSession.busy) { promptSubtreeSearch(recentTab,listing) })
            column.addView(button(R.string.folder_text_search,active && !loading && !pickerOpen &&
                !exportSession.busy && listing.entries.any { FolderTextSearch.eligible(it,listing) }) {
                promptFolderTextSearch(recentTab,listing)
            })
            column.addView(button(R.string.recent_previews,active && !loading && !pickerOpen &&
                !exportSession.busy) { showRecentPreviews(recentTab,listing) })
        }
        val status = when {
            recoveryLoading -> getString(R.string.recovery_loading)
            exportLoading -> getString(R.string.export_loading)
            externalLoading -> getString(R.string.external_loading)
            scanLoading -> getString(R.string.duplicate_loading)
            previewLoading -> getString(R.string.preview_loading)
            loading && pair != null && listing != null -> getString(R.string.pane_reading_peer)
            loading -> getString(R.string.loading)
            message != null -> getString(requireNotNull(message))
            listing is DirectoryResult.Failure -> getString(failureText(listing.reason))
            listing is DirectoryResult.Entries && !listing.complete -> getString(R.string.partial_result, listing.entries.size)
            listing is DirectoryResult.Entries && listing.entries.isEmpty() -> getString(R.string.empty)
            listing is DirectoryResult.Entries -> getString(R.string.entry_count, listing.entries.size)
            else -> getString(R.string.choose_prompt)
        }
        val statusView = text(status, 15f, muted).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, dp(10), 0, dp(10))
        }
        column.addView(statusView)
        transferText = null
        transferBar = null
        if (exportLoading && !recoveryLoading) {
            transferText = text(getString(R.string.transfer_wait), 14f, muted).also { column.addView(it) }
            transferBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                isIndeterminate = true
                contentDescription = getString(R.string.transfer_wait)
            }.also { column.addView(it, LinearLayout.LayoutParams(-1, -2)) }
        }
        val pause = batchPauseRequest
        val stop = batchStopRequest
        if (pause != null && stop != null && active && exportLoading && loading) {
            column.addView(Button(this).apply {
                setText(if (pause.get()) R.string.batch_pause_requested else R.string.batch_pause_request)
                isEnabled = !pause.get() && !stop.get()
                setOnClickListener {
                    if (batchPauseRequest === pause && batchStopRequest === stop &&
                        active && loading && exportLoading && !stop.get()) {
                        pause.set(true)
                        render()
                    }
                }
            })
            column.addView(Button(this).apply {
                setText(if (stop.get()) R.string.batch_stop_requested else R.string.batch_stop_request)
                isEnabled = !stop.get()
                setOnClickListener {
                    if (batchPauseRequest === pause && batchStopRequest === stop &&
                        active && loading && exportLoading) {
                        stop.set(true)
                        render()
                    }
                }
            })
        }
        val primaryPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (pair != null) primaryPanel.addView(text(getString(R.string.pane_active), 14f, accent, true))
        if (listing is DirectoryResult.Entries && listing.entries.isNotEmpty()) {
            val selecting = selection.active(listing)
            val canSelect = active && !loading && !pickerOpen && !exportSession.busy
            val selectionStatus = text("", 14f, accent, true).apply {
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            val rangeStatus = text("", 13f, muted).apply {
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            val entryAdapter = EntryAdapter(emptyList(), listing)
            var copyButton: Button? = null
            var batchButton: Button? = null
            var extensionButton: Button? = null
            var mimeButton: Button? = null
            var renameButton: Button? = null
            var cleanupButton: Button? = null
            var zipCreateButton: Button? = null
            var shareButton: Button? = null
            var clearFiltersButton: Button? = null
            fun validListing() = renderIdentity === identity && active && !loading &&
                !pickerOpen && !exportSession.busy && result === listing
            fun validSelection() = validListing() && selection.active(listing)
            fun refreshSelection(redraw: Boolean = true) {
                val inspection = selection.inspectVisible(entryAdapter.visible(),listing)
                val summary = inspection?.summary
                val enabled = validSelection()
                selectionStatus.text = if (summary == null) {
                    getString(R.string.selection_summary_unavailable)
                } else if (summary.count == 0) {
                    getString(R.string.selection_count,0)
                } else {
                    val bytes = formatKnownBytes(summary.knownFileBytes)
                    getString(R.string.selection_count,summary.count) + "\n" +
                        getString(R.string.selection_details,summary.files,summary.folders,
                            summary.unknownKind,bytes,summary.unknownFileSizes)
                }
                rangeStatus.text = getString(if (selection.hasRangeAnchor)
                    R.string.selection_range_end else R.string.selection_range_start)
                copyButton?.isEnabled = enabled &&
                    inspection?.chosen?.singleOrNull()?.let { ExportPolicy.eligible(it,listing) } == true
                batchButton?.isEnabled = enabled && (summary?.count ?: 0) > 0 && copyHint() != null
                renameButton?.isEnabled = enabled && (summary?.count ?: 0) > 0
                cleanupButton?.isEnabled = enabled && (summary?.count ?: 0) > 0
                zipCreateButton?.isEnabled = enabled &&
                    inspection?.chosen?.let { ZipCreation.admitted(it,listing) } == true
                shareButton?.isEnabled = enabled &&
                    inspection?.chosen?.let { LocalSharePolicy.mime(it,listing) != null } == true
                extensionButton?.isEnabled = enabled && inspection?.extensionMatch == true
                mimeButton?.isEnabled = enabled && inspection?.mimeMatch == true
                if (redraw) entryAdapter.notifyDataSetChanged()
            }
            val list = ListView(this).apply {
                adapter = entryAdapter
                dividerHeight = dp(1)
                setOnItemClickListener { _, _, position, _ ->
                    if (!validListing()) return@setOnItemClickListener
                    entryAdapter.entryAt(position)?.let {
                        if (selecting) {
                            if (validSelection() && selection.toggle(it, listing)) refreshSelection()
                        } else if (it.isDirectory) enterFolder(it, listing) else showProperties(it, listing)
                    }
                }
                setOnItemLongClickListener { _, _, position, _ ->
                    val entry = entryAdapter.entryAt(position)
                    if (entry == null || !validListing()) false else {
                        if (selecting) {
                            if (validSelection()) {
                                selection.selectRange(entry, entryAdapter.visible(), listing)
                                refreshSelection()
                            }
                        } else showProperties(entry, listing)
                        true
                    }
                }
            }
            val preparedEntries = EntryView.Prepared(listing.entries)
            fun updateVisible() {
                if (result !== listing || renderIdentity !== identity) return
                selection.resetRange(listing)
                val visible = preparedEntries.select(filter, order, type)
                entryAdapter.replace(visible)
                clearFiltersButton?.isEnabled = validListing() && (filter.isNotEmpty() || type != EntryFilter.ALL)
                if (selecting) refreshSelection(redraw = false)
                statusView.text = if (recoveryLoading) {
                    getString(R.string.recovery_loading)
                } else if (exportLoading) {
                    getString(R.string.export_loading)
                } else if (externalLoading) {
                    getString(R.string.external_loading)
                } else if (scanLoading) {
                    getString(R.string.duplicate_loading)
                } else if (previewLoading) {
                    getString(R.string.preview_loading)
                } else if (loading) {
                    getString(if (pair != null) R.string.pane_reading_peer else R.string.loading)
                } else if (message != null) {
                    getString(requireNotNull(message))
                } else if (filter.length > EntryView.MAX_QUERY_CHARS) {
                    getString(R.string.search_too_long)
                } else if (!listing.complete) {
                    getString(R.string.filtered_partial, visible.size, listing.entries.size)
                } else if (filter.isNotBlank() || type != EntryFilter.ALL) {
                    getString(R.string.filtered_count, visible.size, listing.entries.size)
                } else {
                    getString(R.string.entry_count, listing.entries.size)
                }
            }
            val search = EditText(this).apply {
                isEnabled = canSelect
                hint = getString(R.string.search_current)
                contentDescription = getString(R.string.search_current)
                setTextColor(foregroundColor)
                setHintTextColor(muted)
                setSingleLine(true)
                inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                isSaveEnabled = false
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                // Restore the bounded invalid marker verbatim before enabling paste admission.
                setText(filter)
                filters = arrayOf(InputFilter { _,start,end,dest,dstart,dend ->
                    EntryView.overflowReplacement(dest.length-(dend-dstart),end-start)
                })
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        if (!validListing()) return
                        val next = s?.toString().orEmpty()
                        if (filter != next && selection.active(listing)) selection.clear(listing)
                        tabs.setFilter(next)
                        updateVisible()
                    }
                    override fun afterTextChanged(s: Editable?) = Unit
                })
            }
            val sortLabels = EntryOrder.entries.map(::orderLabel)
            val sort = Spinner(this).apply {
                isEnabled = canSelect
                contentDescription = getString(R.string.sort_by)
                adapter = ArrayAdapter(this@MainActivity,
                    android.R.layout.simple_spinner_item, sortLabels).apply {
                    setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }
                setSelection(order.ordinal, false)
                onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                    override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                        if (!validListing()) return
                        val next = EntryOrder.entries.getOrNull(position) ?: return
                        if (next == order) return
                        tabs.setOrder(next)
                        updateVisible()
                    }
                }
            }
            val typeLabels = EntryFilter.entries.map(::filterLabel)
            val typeFilter = Spinner(this).apply {
                isEnabled = canSelect
                contentDescription = getString(R.string.filter_type)
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item,
                    typeLabels).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
                setSelection(type.ordinal, false)
                onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                    override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                        if (!validListing()) return
                        val next = EntryFilter.entries.getOrNull(position) ?: return
                        if (next == type) return
                        if (selection.active(listing)) selection.clear(listing)
                        tabs.setType(next)
                        updateVisible()
                    }
                }
            }
            val summary = FolderSummary.from(listing)
            val knownSize = formatKnownBytes(summary.knownFileBytes)
            column.addView(text(getString(R.string.loaded_summary, summary.folders, summary.files,
                summary.unknownKind, knownSize, summary.unknownFileSizes), 13f, muted))
            val searchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            searchRow.addView(search, LinearLayout.LayoutParams(0, -2, 1f))
            clearFiltersButton = button(R.string.filter_clear,
                canSelect && (filter.isNotEmpty() || type != EntryFilter.ALL)) {
                if (validListing() && (filter.isNotEmpty() || type != EntryFilter.ALL)) {
                    if (selection.active(listing)) selection.clear(listing)
                    tabs.clearFilters()
                    // Rebuild controls from one atomic tab state; old callbacks
                    // cannot mutate the new render. No provider refresh.
                    render()
                }
            }.also { searchRow.addView(it, LinearLayout.LayoutParams(-2, -2)) }
            column.addView(searchRow)
            val viewOptions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            viewOptions.addView(typeFilter, LinearLayout.LayoutParams(0, -2, 1f))
            viewOptions.addView(sort, LinearLayout.LayoutParams(0, -2, 1f))
            column.addView(viewOptions)
            val analysisActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            analysisActions.addView(button(R.string.storage_analysis, canSelect) {
                if (validListing()) showStorageAnalysis(listing)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            analysisActions.addView(button(R.string.duplicate_scan, canSelect) {
                if (validListing()) confirmDuplicateScan(listing)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            column.addView(analysisActions)
            column.addView(button(R.string.automation_title,canSelect) {
                if (validListing()) showAutomationPreview(listing)
            })
            column.addView(button(if (selecting) R.string.selection_exit else R.string.selection_start, canSelect) {
                if (validListing()) {
                    if (selection.active(listing)) selection.end() else selection.begin(listing)
                    render()
                }
            })
            if (selecting) {
                column.addView(selectionStatus)
                column.addView(rangeStatus)
                val selectionActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                selectionActions.addView(button(R.string.select_visible, canSelect) {
                    if (validSelection() && selection.selectVisible(entryAdapter.visible(), listing)) refreshSelection()
                })
                if (!listing.complete) column.addView(text(getString(R.string.invert_requires_complete),13f,muted))
                selectionActions.addView(button(R.string.invert_visible, canSelect && listing.complete) {
                    if (validSelection() && selection.invertVisible(entryAdapter.visible(), listing)) refreshSelection()
                })
                selectionActions.addView(button(R.string.clear_selection, canSelect) {
                    if (validSelection() && selection.clear(listing)) refreshSelection()
                })
                extensionButton = button(R.string.select_same_extension,false) {
                    if (validSelection() && selection.selectMatching(
                            SelectionMatch.EXTENSION,entryAdapter.visible(),listing)) refreshSelection()
                }.also { selectionActions.addView(it) }
                mimeButton = button(R.string.select_same_mime,false) {
                    if (validSelection() && selection.selectMatching(
                            SelectionMatch.MIME,entryAdapter.visible(),listing)) refreshSelection()
                }.also { selectionActions.addView(it) }
                renameButton = button(R.string.rename_preview,false) {
                    if (validSelection()) showRenamePreview(listing,entryAdapter.visible())
                }.also { selectionActions.addView(it) }
                shareButton = button(R.string.share_local,false) {
                    if (validSelection()) {
                        val tab = tabs.active
                        val visible = entryAdapter.visible()
                        val chosen = selection.selectedVisible(visible,listing)?.toList()
                        if (tab != null && chosen != null) confirmLocalShare(tab,listing,chosen,visible)
                    }
                }.also { selectionActions.addView(it) }
                zipCreateButton = button(R.string.zip_create_title,false) {
                    if (validSelection()) confirmZipCreation(listing,entryAdapter.visible())
                }.also { selectionActions.addView(it) }
                cleanupButton = button(R.string.cleanup_title,false) {
                    if (validSelection()) showCleanupReview(listing,entryAdapter.visible())
                }.also { selectionActions.addView(it) }
                copyButton = button(R.string.copy_selected, false) {
                    if (validSelection()) {
                        selection.singleVisible(entryAdapter.visible(), listing)?.let {
                            if (ExportPolicy.eligible(it, listing)) confirmCopy(it, listing)
                        }
                    }
                }.also { selectionActions.addView(it) }
                batchButton = button(R.string.batch_preview, false) {
                    if (validSelection()) showBatchPreview(listing, entryAdapter.visible())
                }.also { selectionActions.addView(it) }
                column.addView(HorizontalScrollView(this).apply { addView(selectionActions) })
                refreshSelection()
            }
            primaryPanel.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
            updateVisible()
        }
        // Reserve list space in both modes. With no loaded list, the entire
        // controls/status area remains reachable on compact or enlarged-text screens.
        fun attachPanels(panel: View?) {
            val header = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            while (column.childCount > 0) {
                val child = column.getChildAt(0)
                column.removeViewAt(0)
                header.addView(child)
            }
            column.addView(ScrollView(this).apply {
                isFillViewport = false
                addView(header, ViewGroup.LayoutParams(-1, -2))
            }, LinearLayout.LayoutParams(-1, 0, if (panel == null) 1f else 2f))
            if (panel != null) column.addView(panel, LinearLayout.LayoutParams(-1, 0, 3f))
        }
        val hasPrimaryList = listing is DirectoryResult.Entries && listing.entries.isNotEmpty()
        if (pair != null) {
            val peerId = tabs.active?.id?.let(pair::other)
            val peer = openTabs.firstOrNull { it.id == peerId }
            if (peer != null) {
                val secondary = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundColor(Color.rgb(21, 36, 58))
                    setPadding(dp(4), dp(4), dp(4), dp(4))
                }
                val label = peer.trail.currentName?.let(DisplayLabel::safe)?.take(80)
                    ?.ifBlank { null } ?: getString(R.string.selected_root)
                val peerIndex = openTabs.indexOfFirst { it.id == peer.id } + 1
                secondary.addView(Button(this).apply {
                    text = getString(R.string.pane_activate, peerIndex, label)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    isEnabled = navigationEnabled
                    setOnClickListener { if (renderIdentity === identity) switchTab(peer.id) }
                })
                val other = passiveResult?.takeIf { it.matches(peer) }?.listing
                when (other) {
                    is DirectoryResult.Entries -> {
                        val visible = EntryView.select(other.entries, peer.filter, peer.order, type = peer.type)
                        secondary.addView(text(if (peer.filter.length > EntryView.MAX_QUERY_CHARS)
                            getString(R.string.search_too_long)
                        else getString(if (other.complete) R.string.pane_count
                            else R.string.pane_partial, visible.size, other.entries.size), 12f, muted))
                        if (visible.isNotEmpty()) {
                            secondary.addView(ListView(this).apply {
                                adapter = EntryAdapter(visible, other)
                                dividerHeight = dp(1)
                                setOnItemClickListener { _, _, _, _ ->
                                    if (renderIdentity === identity && navigationEnabled) switchTab(peer.id)
                                }
                            }, LinearLayout.LayoutParams(-1, 0, 1f))
                        }
                    }
                    is DirectoryResult.Failure -> secondary.addView(text(getString(failureText(other.reason)), 13f, muted))
                    null -> secondary.addView(text(getString(if (loading) R.string.loading else R.string.pane_refresh), 13f, muted))
                }
                val wide = ExplorerPanes.sideBySide(resources.configuration.screenWidthDp)
                val panels = LinearLayout(this).apply {
                    orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                }
                fun addPanel(view: View) {
                    panels.addView(view, if (wide) LinearLayout.LayoutParams(0, -1, 1f)
                        else LinearLayout.LayoutParams(-1, 0, 1f))
                }
                if (tabs.active?.id == pair.first) { addPanel(primaryPanel); addPanel(secondary) }
                else { addPanel(secondary); addPanel(primaryPanel) }
                attachPanels(panels)
            } else attachPanels(primaryPanel.takeIf { hasPrimaryList })
        } else {
            attachPanels(primaryPanel.takeIf { hasPrimaryList })
        }
        setContentView(column)
        column.requestApplyInsets()
        updateBackCallback()
    }

    private inner class EntryAdapter(private var entries: List<DirectoryEntry>,
                                     private val listing: DirectoryResult.Entries) : BaseAdapter() {
        fun entryAt(position: Int): DirectoryEntry? = entries.getOrNull(position)
        fun visible(): List<DirectoryEntry> = entries
        fun replace(next: List<DirectoryEntry>) {
            entries = next
            notifyDataSetChanged()
        }
        override fun getCount() = entries.size
        override fun getItem(position: Int) = entries[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun areAllItemsEnabled() = true
        override fun isEnabled(position: Int) = position in entries.indices
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = convertView as? LinearLayout ?: LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = dp(56)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                addView(text("", 17f, foregroundColor, true).apply {
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                })
                addView(text("", 13f, muted))
            }
            val entry = getItem(position)
            val label = DisplayLabel.safe(entry.displayName).ifBlank { getString(R.string.unknown_name) }
            val selected = selection.contains(entry, listing)
            row.setBackgroundColor(if (selected) Color.rgb(36, 87, 167) else Color.TRANSPARENT)
            row.isActivated = selected
            row.isSelected = selected
            (row.getChildAt(0) as TextView).text = if (selection.active(listing))
                getString(if (selected) R.string.selection_row_checked else R.string.selection_row_unchecked, label)
            else label
            (row.getChildAt(1) as TextView).text = when {
                entry.virtualDocument == true -> getString(R.string.virtual_document_kind)
                entry.isDirectory -> getString(R.string.folder)
                StorageAnalysis.kindOf(entry) == null -> getString(R.string.metadata_unknown)
                entry.sizeBytes != null -> getString(R.string.file_size,
                    android.text.format.Formatter.formatFileSize(this@MainActivity, entry.sizeBytes))
                else -> getString(R.string.unknown_size)
            }
            return row
        }
    }

    companion object {
        // Preserve the old saved-state key and fail-closed counter migration.
        private const val PICKER_NEXT_CODE = "filerion.export.next_code"
        @Volatile private var explorerLockPersistenceUncertain = false
    }
}
