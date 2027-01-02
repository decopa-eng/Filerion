package com.decopa.filerion.core

import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Foreground, main-thread-confined FTPS browser coordinator.
 * Work.run is worker-only and one-shot; finish is main-thread-only.
 * Only the current listing and its exact rows authorize navigation/staging.
 * Transport authentication is injected and must be freshly scoped per open.
 * No default connection, credential persistence or external publication.
 */
internal class FtpsBrowserSession(private val client: FtpsReadOnly,
                                 live: () -> Boolean = { true }) : AutoCloseable {
    // Default is for controlled host fixtures; real adapters must supply
    // the exact live authority before admitting a production session.
    private val admission = RemoteSessionAdmission(live)
    internal enum class Status { LISTED, STAGED, FAILED, CANCELLED }
    internal data class Completion(val status: Status, val operationId: UUID? = null,
                                   val receipt: PrivateStageReceipt? = null)

    internal sealed interface Outcome {
        data class Listed(val listing: FtpsReadOnly.Listing) : Outcome
        data class Staged(val receipt: PrivateStageReceipt) : Outcome
        data object Failed : Outcome
        data object Cancelled : Outcome
    }

    internal class Work internal constructor(
        val operationId: UUID?,
        private val admission: RemoteSessionAdmission,
        private val execute: (() -> Boolean, (TransferProgress) -> Unit) -> Outcome
    ) {
        private val started = AtomicBoolean(false)
        private val cancellation = AtomicBoolean(false)
        private val result = AtomicReference<Outcome?>(null)
        private val sample = AtomicReference<TransferProgress?>(null)
        val progress: TransferProgress? get() = sample.get()
        val cancelled: Boolean get() = cancellation.get() || !admission.permitted()
        internal fun cancel() { cancellation.set(true) }
        internal fun outcome(): Outcome? = result.get()

        fun run(): Boolean {
            if (!started.compareAndSet(false,true)) return false
            fun stopped() = cancelled || Thread.currentThread().isInterrupted
            val value = try {
                if (stopped()) Outcome.Cancelled else execute(::stopped) { sample.set(it) }
            } catch (_: StagedCopy.Cancelled) {
                Outcome.Cancelled
            } catch (_: Exception) {
                if (stopped()) Outcome.Cancelled else Outcome.Failed
            }
            result.set(if (stopped()) Outcome.Cancelled else value)
            return true
        }

        internal fun abandon(): Boolean {
            if (!started.compareAndSet(false,true)) return false
            cancel()
            result.set(Outcome.Cancelled)
            return true
        }
        override fun toString(): String = "FtpsBrowserSession.Work(redacted)"
    }

    private var path = emptyList<String>()
    private var visible: FtpsReadOnly.Listing? = null
    private var active: Work? = null
    private var closed = false
    val admitted: Boolean get() = !closed && admission.permitted()
    val current: FtpsReadOnly.Listing? get() = if (admitted) visible else null
    val depth: Int get() = path.size
    val busy: Boolean get() = active != null
    val progress: TransferProgress? get() = active?.progress
    val cancelling: Boolean get() = active?.cancelled == true

    private fun load(target: List<String>): Work? {
        if (!admitted || busy) return null
        visible = null
        return Work(null,admission) { cancelled, _ ->
            Outcome.Listed(client.list(target,cancelled))
        }.also { active = it }
    }

    fun refresh(): Work? = load(path)

    private fun selected(listing: FtpsReadOnly.Listing, entry: FtpsReadOnly.Entry): Boolean =
        admitted && !busy && visible === listing && listing.entries.any { it === entry }

    fun enter(listing: FtpsReadOnly.Listing, entry: FtpsReadOnly.Entry): Work? =
        if (selected(listing,entry) && entry.attributes.kind == FtpsMachineFacts.Kind.DIRECTORY)
            load(path+entry.name) else null

    fun ancestor(relativeDepth: Int): Work? =
        if (relativeDepth in 0 until depth) load(path.take(relativeDepth)) else null

    fun up(): Work? = ancestor(depth-1)

    fun canStage(listing: FtpsReadOnly.Listing, entry: FtpsReadOnly.Entry): Boolean =
        selected(listing,entry) && entry.attributes.kind == FtpsMachineFacts.Kind.FILE &&
            entry.attributes.modified != null &&
            entry.attributes.bytes?.let { it in 0..FtpsReadOnly.MAX_BYTES } == true

    fun stage(listing: FtpsReadOnly.Listing, entry: FtpsReadOnly.Entry): Work? {
        if (!canStage(listing,entry)) return null
        val id = UUID.randomUUID()
        // Consume the visible snapshot. A retry requires an explicit refresh.
        visible = null
        return Work(id,admission) { cancelled, progress ->
            Outcome.Staged(client.stage(listing,entry,id,cancelled,progress))
        }.also { active = it }
    }

    fun cancel(): Boolean {
        val work = active ?: return false
        work.cancel()
        return true
    }

    fun abandon(work: Work): Completion? {
        if (closed || active !== work || !work.abandon()) return null
        return finish(work)
    }

    fun finish(work: Work): Completion? {
        if (closed || active !== work) return null
        val result = work.outcome() ?: return null
        active = null
        if (work.cancelled || result === Outcome.Cancelled) {
            if (!admitted) {
                visible = null
                path = emptyList()
            }
            return Completion(Status.CANCELLED,work.operationId)
        }
        return when (result) {
            is Outcome.Listed -> {
                if (work.operationId != null) Completion(Status.FAILED,work.operationId)
                else {
                    path = result.listing.relative
                    visible = result.listing
                    Completion(Status.LISTED)
                }
            }
            is Outcome.Staged -> if (result.receipt.operationId == work.operationId)
                Completion(Status.STAGED,work.operationId,result.receipt)
            else Completion(Status.FAILED,work.operationId)
            else -> Completion(Status.FAILED,work.operationId)
        }
    }

    override fun close() {
        closed = true
        admission.retire()
        active?.cancel()
        active = null
        visible = null
        path = emptyList()
    }
}
