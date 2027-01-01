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
import android.widget.EditText
import android.text.InputFilter
import android.text.InputType
import android.view.View
import com.decopa.filerion.core.EntryView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.decopa.filerion.core.DocumentComparison
import com.decopa.filerion.core.ExportRequestCodes
import com.decopa.filerion.core.StagedCopy
import com.decopa.filerion.core.SinglePickerResult
import com.decopa.filerion.storage.observedInputStream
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
        private const val NEXT_PICKER_CODE = "comparison_next_picker_code"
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
    private enum class Slot { FIRST, SECOND }
    private var active = false
    private var picking: Slot? = null
    private var pickerCodes = ExportRequestCodes()
    private var first: Uri? = null
    private var second: Uri? = null
    private var job: Job? = null
    private var result: DocumentComparison.Result? = null
    private var showMatchingLines = false
    private var notice: Int? = null
    private var screen = Any()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Save only a monotonically advancing request counter, never the
        // selected documents, slot, pending authority or comparison result.
        pickerCodes = ExportRequestCodes(savedInstanceState?.getInt(
            NEXT_PICKER_CODE, ExportRequestCodes.LAST+1) ?: ExportRequestCodes.FIRST)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        render()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(NEXT_PICKER_CODE,pickerCodes.nextUnused)
        super.onSaveInstanceState(outState)
    }
    override fun onResume() {
        super.onResume()
        active = true
        render()
    }
    override fun onPause() {
        active = false
        job?.stop()
        job = null
        result = null
        showMatchingLines = false
        notice = null
        // Retain only the other explicitly selected URI while our own
        // system picker is outstanding. Ordinary backgrounding clears both.
        if (picking == null) {
            first = null
            second = null
        }
        render()
        super.onPause()
    }
    override fun onDestroy() {
        pickerCodes.clear()
        picking = null
        first = null
        second = null
        job?.stop()
        super.onDestroy()
    }
    @Suppress("DEPRECATION")
    private fun pick(slot: Slot) {
        if (!active || picking != null || job != null) return
        val code = pickerCodes.allocate()
        if (code == null) {
            notice = R.string.compare_failed
            render()
            return
        }
        result = null
        notice = null
        // Never silently fall back to the previous selection after a
        // cancelled or rejected replacement.
        if (slot == Slot.FIRST) first = null else second = null
        picking = slot
        render()
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "*/*"
                addCategory(Intent.CATEGORY_OPENABLE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },code)
        } catch (_: Exception) {
            pickerCodes.clear()
            picking = null
            notice = R.string.compare_failed
            render()
        }
    }
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        val slot = picking ?: return
        if (!pickerCodes.consume(requestCode)) return
        picking = null
        if (resultCode != RESULT_OK) {
            if (active) render()
            return
        }
        val clip = data?.clipData
        val uri = SinglePickerResult.resolve(data?.data,clip?.itemCount) { clip?.getItemAt(0)?.uri }
        // A single data URI is required; accept matching redundant ClipData
        // but never a conflicting or multi-item result.
        val other = if (slot == Slot.FIRST) second else first
        if (data == null || data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION == 0 ||
            uri == null || uri == other || uri.scheme != "content" ||
            uri.authority.isNullOrBlank()) {
            notice = R.string.compare_pair_required
            if (active) render()
            return
        }
        if (slot == Slot.FIRST) first = uri else second = uri
        if (active) render()
    }

    private fun hasRead(uri: Uri): Boolean =
        uri.scheme == "content" && !uri.authority.isNullOrBlank() &&
            checkUriPermission(uri,Process.myPid(),Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED

    private fun hasPairRead(pair: Pair<Uri,Uri>): Boolean =
        try { hasRead(pair.first) && hasRead(pair.second) }
        catch (_: RuntimeException) { false }

    private fun clearDeniedPair() {
        first = null
        second = null
        result = null
        notice = R.string.access_denied
    }

    private fun open(uri: Uri, owner: Job, maxBytes: Long): InputStream {
        if (owner.cancelled()) throw StagedCopy.Cancelled()
        if (!hasRead(uri)) throw SecurityException("Read unavailable")
        if (!DocumentsContract.isDocumentUri(this,uri)) throw IOException("Unsupported document")
        if (owner.cancelled()) throw StagedCopy.Cancelled()
        val descriptor = contentResolver.openAssetFileDescriptor(uri,"r",owner.signal)
            ?: throw IOException("Read unavailable")
        return descriptor.observedInputStream(maxBytes,owner::cancelled)
    }
    private fun compare(pair: Pair<Uri,Uri>, textMode: Boolean = false, normalize: Boolean = false,
                        bytePositions: Boolean = false, range: DocumentComparison.ByteRange? = null) {
        if (!active || picking != null || job != null ||
            first != pair.first || second != pair.second || pair.first == pair.second) return
        if (!hasPairRead(pair)) {
            clearDeniedPair()
            render()
            return
        }
        val owner = Job()
        job = owner
        result = null
        showMatchingLines = false
        notice = R.string.compare_working
        render()
        try {
            worker.execute {
                var denied = false
                val observed = try {
                    val limit = when {
                        // Range work is bounded in the core; a large declared
                        // document may contain a small admissible range.
                        range != null -> Long.MAX_VALUE
                        textMode -> com.decopa.filerion.core.TextDraftPolicy.MAX_BYTES.toLong()
                        bytePositions -> DocumentComparison.MAX_BYTE_DIFF_BYTES.toLong()
                        else -> DocumentComparison.MAX_BYTES
                    }
                    val firstRead = { open(pair.first,owner,limit) }
                    val secondRead = { open(pair.second,owner,limit) }
                    val checkAccess = {
                        if (!hasPairRead(pair)) throw SecurityException("Comparison scope denied")
                    }
                    when {
                        range != null -> DocumentComparison.compareRangeScoped(range,firstRead,secondRead,owner::cancelled,checkAccess)
                        textMode -> DocumentComparison.compareTextScoped(firstRead,secondRead,owner::cancelled,normalize,checkAccess)
                        bytePositions -> DocumentComparison.compareBytePositionsScoped(firstRead,secondRead,owner::cancelled,checkAccess)
                        else -> DocumentComparison.compareScoped(firstRead,secondRead,owner::cancelled,checkAccess)
                    }
                } catch (_: SecurityException) { denied = true; null }
                catch (_: Exception) { null }
                runOnUiThread {
                    if (!active || job !== owner) return@runOnUiThread
                    job = null
                    // A denial observed by the worker is terminal for this pair,
                    // even if the grant appears restored by result delivery.
                    if (denied || !hasPairRead(pair)) {
                        clearDeniedPair()
                        render()
                        return@runOnUiThread
                    }
                    result = if (owner.cancelled()) null else observed
                    notice = when {
                        owner.cancelled() -> R.string.compare_stopped
                        observed == null -> when {
                            range != null -> R.string.compare_range_failed
                            textMode -> R.string.compare_text_failed
                            bytePositions -> R.string.compare_byte_failed
                            else -> R.string.compare_failed
                        }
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
        // Never republish retained results on a render after observed denial.
        if (active && picking == null && job == null && result != null) {
            val a = first
            val b = second
            if (a == null || b == null || !hasPairRead(a to b)) clearDeniedPair()
        }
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
        val selectable = picking == null && job == null
        button(if (first == null) R.string.compare_choose_first else R.string.compare_replace_first,
            selectable) { pick(Slot.FIRST) }
        button(if (second == null) R.string.compare_choose_second else R.string.compare_replace_second,
            selectable) { pick(Slot.SECOND) }
        val a = first
        val b = second
        button(R.string.compare_start,selectable && a != null && b != null && a != b) {
            if (a != null && b != null) compare(a to b)
        }
        button(R.string.compare_byte_start,selectable && a != null && b != null && a != b) {
            if (a != null && b != null) compare(a to b,bytePositions=true)
        }
        line(getString(R.string.compare_byte_limit))
        line(getString(R.string.compare_range_notice))
        fun rangeField(label: Int, initial: String) = EditText(this).apply {
            hint = getString(label)
            contentDescription = hint
            inputType = InputType.TYPE_CLASS_NUMBER
            isSingleLine = true
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            // An oversized paste is invalid, not silently a different number.
            filters = arrayOf(InputFilter { _,start,end,dest,dstart,dend ->
                EntryView.overflowReplacement(dest.length-(dend-dstart),end-start)
            })
            setText(initial)
            isEnabled = active && selectable && a != null && b != null
        }
        val offset = rangeField(R.string.compare_range_offset,"0")
        val length = rangeField(R.string.compare_range_length,"4096")
        column.addView(offset)
        column.addView(length)
        button(R.string.compare_range_start,selectable && a != null && b != null && a != b) {
            val range = DocumentComparison.parseRange(offset.text.toString(),length.text.toString())
            if (range == null) length.error = getString(R.string.compare_range_invalid)
            else if (a != null && b != null) compare(a to b,range=range)
        }
        button(R.string.compare_text_start,selectable && a != null && b != null && a != b) {
            if (a != null && b != null) compare(a to b,textMode=true)
        }
        button(R.string.compare_text_normalized_start,selectable && a != null && b != null && a != b) {
            if (a != null && b != null) compare(a to b,textMode=true,normalize=true)
        }
        line(getString(R.string.compare_text_normalized_basis))
        line(getString(R.string.compare_text_limit))
        button(R.string.compare_clear,selectable && (a != null || b != null || result != null)) {
            first = null
            second = null
            result = null
            notice = null
            render()
        }
        result?.let {
            val diff = it.difference
            line(getString(when {
                it.rangeDifference != null && it.matched -> R.string.compare_range_match
                it.rangeDifference != null -> R.string.compare_range_different
                diff != null && it.matched -> R.string.compare_text_match
                diff != null -> R.string.compare_text_exact_different
                it.byteDifference != null && it.matched -> R.string.compare_byte_match
                it.byteDifference != null -> R.string.compare_byte_different
                it.matched -> R.string.compare_match
                else -> R.string.compare_different
            }))
            it.normalizedMatched?.let { same ->
                line(getString(if (same) R.string.compare_text_normalized_match
                    else R.string.compare_text_normalized_different))
                line(getString(R.string.compare_text_normalized_basis))
            }
            val rangeResult = it.rangeDifference
            if (rangeResult == null) line(getString(R.string.compare_sizes,it.firstBytes,it.secondBytes))
            else {
                line(getString(R.string.compare_range_coverage,rangeResult.range.offset,rangeResult.range.length))
                rangeResult.difference.firstOffset?.let { offset ->
                    line(getString(R.string.compare_byte_offset,offset))
                }
                line(getString(R.string.compare_byte_count,rangeResult.difference.differingPositions))
                line(getString(R.string.compare_range_basis))
            }
            it.byteDifference?.let { detail ->
                detail.firstOffset?.let { offset ->
                    line(getString(R.string.compare_byte_offset,offset))
                }
                line(getString(R.string.compare_byte_count,detail.differingPositions))
                line(getString(R.string.compare_byte_basis))
            }
            if (diff != null) {
                line(getString(R.string.compare_text_encodings,diff.firstEncoding,diff.secondEncoding))
                if (diff.firstBom != diff.secondBom)
                    line(getString(if (diff.firstBom) R.string.compare_text_bom_removed
                        else R.string.compare_text_bom_added))
                val removed = diff.rows.count { it.secondNumber == null }
                val added = diff.rows.count { it.firstNumber == null }
                val matching = diff.rows.size-removed-added
                line(getString(R.string.compare_text_counts,removed,added,matching))
                if (matching > 0) {
                    button(if (showMatchingLines) R.string.compare_text_hide_matching
                        else R.string.compare_text_show_matching,true) {
                        if (a == null || b == null || !hasPairRead(a to b)) {
                            clearDeniedPair()
                            showMatchingLines = false
                        } else showMatchingLines = !showMatchingLines
                        render()
                    }
                }
                val visibleRows = diff.rows.filter {
                    showMatchingLines || it.firstNumber == null || it.secondNumber == null
                }
                if (visibleRows.isNotEmpty()) line(visibleRows.joinToString("\n\n") { row ->
                    val ending = if (row.ending == DocumentComparison.Ending.NONE)
                        getString(R.string.compare_text_no_ending) else row.ending.name
                    val safe = buildString(row.text.length) {
                        for (ch in row.text) append(if (ch == '\t') ch else
                            com.decopa.filerion.core.DisplayLabel.safeChar(ch))
                    }
                    when {
                        row.secondNumber == null -> getString(R.string.compare_text_removed,
                            requireNotNull(row.firstNumber),ending,safe)
                        row.firstNumber == null -> getString(R.string.compare_text_added,
                            row.secondNumber,ending,safe)
                        else -> getString(R.string.compare_text_matching,row.firstNumber,
                            row.secondNumber,ending,safe)
                    }
                })
                line(getString(R.string.compare_text_display_notice))
            }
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
