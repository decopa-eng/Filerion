package com.decopa.filerion.core

/** Advisory snapshot preview only; no execution, write permission or reservation. */
internal enum class BatchCopyStatus {
    AVAILABLE_IN_SNAPSHOT, UNSUPPORTED_SOURCE, UNKNOWN_SIZE, SOURCE_ALIAS,
    TARGET_CONFLICT, BATCH_CONFLICT, TARGET_INCOMPLETE
}
internal data class BatchCopyRow(val source: DirectoryEntry, val status: BatchCopyStatus)
internal data class BatchCopyPreview(val rows: List<BatchCopyRow>, val availableBytes: Long,
                                     val withinBudget: Boolean)
internal object BatchCopyPolicy {
    const val MAX_TOTAL_BYTES = 128L * 1024 * 1024

    fun plan(source: DirectoryResult.Entries, selected: List<DirectoryEntry>,
             target: DirectoryResult.Entries, sameAuthority: Boolean): BatchCopyPreview? {
        if (source.entries.size > DirectoryListing.MAX_ENTRIES ||
            target.entries.size > DirectoryListing.MAX_ENTRIES ||
            selected.isEmpty() || selected.size > source.entries.size) return null
        val sourceById = source.entries.associateBy { it.documentId }
        val targetById = target.entries.associateBy { it.documentId }
        if (sourceById.size != source.entries.size || targetById.size != target.entries.size ||
            selected.map { it.documentId }.toSet().size != selected.size ||
            selected.any { sourceById[it.documentId] !== it }) return null
        val occupied = target.entries.mapTo(HashSet()) { DestinationNamePolicy.key(it.displayName) }
        val keys = selected.map { DestinationNamePolicy.key(it.displayName) }
        val counts = keys.groupingBy { it }.eachCount()
        var total = 0L
        val rows = selected.mapIndexed { index, entry ->
            val key = keys[index]
            val status = when {
                !ExportPolicy.eligible(entry, source) -> BatchCopyStatus.UNSUPPORTED_SOURCE
                sameAuthority && entry.documentId in targetById -> BatchCopyStatus.SOURCE_ALIAS
                key in occupied -> BatchCopyStatus.TARGET_CONFLICT
                (counts[key] ?: 0) > 1 -> BatchCopyStatus.BATCH_CONFLICT
                !target.complete -> BatchCopyStatus.TARGET_INCOMPLETE
                entry.sizeBytes == null -> BatchCopyStatus.UNKNOWN_SIZE
                else -> {
                    total += entry.sizeBytes
                    BatchCopyStatus.AVAILABLE_IN_SNAPSHOT
                }
            }
            BatchCopyRow(entry, status)
        }
        return BatchCopyPreview(rows, total, total <= MAX_TOTAL_BYTES)
    }
}

/** A one-shot private staging plan for an exact complete, bound selection
 * and advisory target observation. It never grants target writes or removal.
 * Each successful item has its own SafeCore journal and receipt. */
internal class BatchStagePlan private constructor(
    val source: DirectoryResult.Entries, val target: DirectoryResult.Entries,
    rows: List<BatchCopyRow>
) {
    val rows: List<BatchCopyRow> = java.util.Collections.unmodifiableList(ArrayList(rows))
    private val consumed = java.util.concurrent.atomic.AtomicBoolean(false)

    enum class State { SKIPPED, PREPARED, FAILED, CANCELLED, NOT_ATTEMPTED }
    data class Outcome(val row: BatchCopyRow, val state: State,
                       val operationId: java.util.UUID? = null,
                       val receipt: PrivateStageReceipt? = null)

    /** Trusted synchronous scoped staging adapter only. Stop on first
     * failure/cancel; never roll back or retry any earlier item. */
    fun execute(cancelled: () -> Boolean,
                stage: (DirectoryEntry,java.util.UUID) -> PrivateStageReceipt): List<Outcome> {
        if (!consumed.compareAndSet(false,true)) throw java.io.IOException("Batch plan already consumed")
        var stopped = false
        val outcomes = rows.map { row ->
            when {
                row.status != BatchCopyStatus.AVAILABLE_IN_SNAPSHOT -> Outcome(row,State.SKIPPED)
                stopped -> Outcome(row,State.NOT_ATTEMPTED)
                cancelled() || Thread.currentThread().isInterrupted -> {
                    stopped = true
                    Outcome(row,State.CANCELLED)
                }
                else -> {
                    val id = java.util.UUID.randomUUID()
                    try {
                        val receipt = stage(row.source,id)
                        if (receipt.operationId != id || receipt.evidence.bytes != row.source.sizeBytes)
                            throw java.io.IOException("Batch receipt mismatch")
                        Outcome(row,State.PREPARED,id,receipt)
                    } catch (failure: Exception) {
                        stopped = true
                        if (failure is InterruptedException) Thread.currentThread().interrupt()
                        Outcome(row,if (failure is StagedCopy.Cancelled ||
                            failure is InterruptedException || Thread.currentThread().isInterrupted ||
                            cancelled()) State.CANCELLED else State.FAILED,id)
                    }
                }
            }
        }
        return java.util.Collections.unmodifiableList(outcomes)
    }

    companion object {
        const val MAX_ITEMS = 32
        fun create(source: DirectoryResult.Entries, selected: List<DirectoryEntry>,
                   target: DirectoryResult.Entries): BatchStagePlan? {
            val a = source.treeIdentity ?: return null
            val b = target.treeIdentity ?: return null
            if (!source.complete || !target.complete || selected.size !in 1..MAX_ITEMS ||
                (a.authority == b.authority && a.folderId == b.folderId)) return null
            val preview = BatchCopyPolicy.plan(source,selected,target,a.authority == b.authority)
                ?: return null
            if (!preview.withinBudget || preview.rows.none {
                    it.status == BatchCopyStatus.AVAILABLE_IN_SNAPSHOT }) return null
            return BatchStagePlan(source,target,preview.rows)
        }
    }
}

/** Activity-instance-only publication review. Each attempt consumes a distinct
 * prepared receipt and requires a freshly bound source observation and a new
 * explicit picker. No replay, implicit destination, or persistent authority. */
internal class BatchSaveSession(
    val source: TreeListingIdentity,
    outcomes: List<BatchStagePlan.Outcome>,
    sourceFingerprints: Set<String>
) {
    enum class State { SKIPPED, READY, FAILED_PREPARATION, CANCELLED_PREPARATION,
        NOT_ATTEMPTED, PICKING, COMMITTED, FAILED, CANCELLED, UNRESOLVED }
    data class Row(val outcome: BatchStagePlan.Outcome, val state: State)
    class Ticket internal constructor(val index: Int, val entry: DirectoryEntry,
        val receipt: PrivateStageReceipt, excluded: Set<String>) {
        val excludedTargets: Set<String> = java.util.Collections.unmodifiableSet(HashSet(excluded))
    }
    private val items = outcomes.map { outcome ->
        Row(outcome,when (outcome.state) {
            BatchStagePlan.State.SKIPPED -> State.SKIPPED
            BatchStagePlan.State.PREPARED -> State.READY
            BatchStagePlan.State.FAILED -> State.FAILED_PREPARATION
            BatchStagePlan.State.CANCELLED -> State.CANCELLED_PREPARATION
            BatchStagePlan.State.NOT_ATTEMPTED -> State.NOT_ATTEMPTED
        })
    }.toMutableList()
    private val excluded = HashSet(sourceFingerprints)
    private var inFlight: Ticket? = null
    private var stopped = false
    init {
        require(items.size in 1..BatchStagePlan.MAX_ITEMS &&
            items.map { it.outcome.row.source.documentId }.toSet().size == items.size &&
            excluded.size == items.size && excluded.all { MergeSourceExclusion.validFingerprint(it) })
        require(items.all { row ->
            (row.state == State.READY) == (row.outcome.receipt != null) &&
                (row.outcome.receipt == null || row.outcome.receipt.operationId == row.outcome.operationId)
        })
        require(items.mapNotNull { it.outcome.receipt?.operationId }.let { it.size == it.toSet().size })
    }
    val rows: List<Row> get() = items.toList()
    val awaiting: Boolean get() = inFlight != null
    fun owns(ticket: Ticket): Boolean = inFlight === ticket
    fun matches(current: DirectoryResult.Entries): Boolean =
        current.complete && current.treeIdentity == source

    fun begin(index: Int,current: DirectoryResult.Entries): Ticket? {
        if (stopped || inFlight != null || !matches(current)) return null
        val row = items.getOrNull(index)?.takeIf { it.state == State.READY } ?: return null
        val original = row.outcome.row.source
        val entry = current.entries.singleOrNull { it.documentId == original.documentId }
            ?.takeIf { it == original && ExportPolicy.eligible(it,current) } ?: return null
        val ticket = Ticket(index,entry,requireNotNull(row.outcome.receipt),excluded)
        items[index] = row.copy(state=State.PICKING)
        inFlight = ticket
        return ticket
    }

    fun finish(ticket: Ticket, receipt: NewDocumentReceipt?): Boolean {
        if (inFlight !== ticket) return false
        if (receipt == null || receipt.operationId != ticket.receipt.operationId ||
            receipt.evidence != ticket.receipt.evidence ||
            !MergeSourceExclusion.validFingerprint(receipt.targetSha256) ||
            !excluded.add(receipt.targetSha256)) {
            stop(State.UNRESOLVED)
            return false
        }
        items[ticket.index] = items[ticket.index].copy(state=State.COMMITTED)
        inFlight = null
        return true
    }

    fun fail(ticket: Ticket,state: State) {
        require(state == State.FAILED || state == State.CANCELLED || state == State.UNRESOLVED)
        if (inFlight === ticket) stop(state)
    }

    fun cancelPicker() { if (inFlight != null) stop(State.CANCELLED) }

    private fun stop(state: State) {
        val ticket = inFlight ?: return
        items[ticket.index] = items[ticket.index].copy(state=state)
        inFlight = null
        stopped = true
        for (i in items.indices) if (items[i].state == State.READY)
            items[i] = items[i].copy(state=State.NOT_ATTEMPTED)
    }
}
