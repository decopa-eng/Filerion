package com.decopa.filerion.core

import java.util.Collections
import java.util.UUID

/** Offline comparison of independently mapped file identities. No provider
 * access, name/path matching, wall-clock ordering or mutation authority. */
internal object SyncPreview {
    const val MAX_ITEMS = 512

    data class Scope(val local: UUID, val remote: UUID) {
        init { require(local != remote) }
    }
    data class Item(val mapping: UUID, val objectId: String, val version: String?,
                    val content: StagedCopyEvidence?) {
        init {
            require(objectId.isNotBlank() && objectId.length <= 4096)
            require(version == null || (version.isNotBlank() && version.length <= 4096))
        }
    }

    /** Adapter-owned generation, not a timestamp or a live permission proof. */
    class Snapshot(val scope: UUID, val generation: Long, val complete: Boolean,
                   items: List<Item>) {
        private val mapped: Map<UUID, Item>
        private val identities: Map<String, UUID>
        init {
            require(generation > 0 && items.size <= MAX_ITEMS)
            val byKey = LinkedHashMap<UUID, Item>()
            val byId = HashMap<String, UUID>()
            for (item in items) {
                require(byId.put(item.objectId,item.mapping) == null &&
                    byKey.put(item.mapping,item) == null)
            }
            mapped = Collections.unmodifiableMap(byKey)
            identities = Collections.unmodifiableMap(byId)
        }
        internal fun keys(): Set<UUID> = mapped.keys
        internal operator fun get(key: UUID): Item? = mapped[key]
        internal fun agrees(other: Snapshot): Boolean =
            scope == other.scope && generation == other.generation &&
                complete == other.complete && mapped == other.mapped
        internal fun remapped(previous: Snapshot): Boolean =
            identities.any { (id,key) -> previous.identities[id]?.let { it != key } == true }
    }

    /** Explicit supplied prior matched snapshots; shape validation only. */
    class Baseline(val scope: Scope, val local: Snapshot, val remote: Snapshot) {
        init {
            require(local.scope == scope.local && remote.scope == scope.remote)
            require(local.complete && remote.complete && local.keys() == remote.keys())
            require(local.keys().all { key ->
                val l = requireNotNull(local[key])
                val r = requireNotNull(remote[key])
                l.version != null && r.version != null &&
                    l.content != null && l.content == r.content
            })
        }
    }

    enum class Mode { LOCAL_TO_REMOTE, REMOTE_TO_LOCAL, TWO_WAY }
    enum class Decision {
        MATCHED_CONTENT, REVIEW_NEW_LOCAL_COPY, REVIEW_NEW_REMOTE_COPY,
        REVIEW_LOCAL_UPDATE, REVIEW_REMOTE_UPDATE, REVIEW_CONFLICT,
        REVIEW_MISSING, REVIEW_UNKNOWN, REVIEW_DIRECTION
    }
    enum class Block { WRONG_SCOPE, INCOMPLETE, STALE, REMAPPED, LIMIT }
    data class Row(val mapping: UUID, val local: Item?, val remote: Item?,
                   val decision: Decision)
    sealed interface Result {
        data class Blocked(val reason: Block) : Result
        /** Display metadata only. No delete decision or executable capability. */
        class Plan internal constructor(val scope: Scope, val mode: Mode,
                    val localGeneration: Long, val remoteGeneration: Long,
                    val baselineLocalGeneration: Long?, val baselineRemoteGeneration: Long?,
                    rows: List<Row>) : Result {
            val rows: List<Row> = Collections.unmodifiableList(ArrayList(rows))
        }
    }

    fun compare(scope: Scope, mode: Mode, local: Snapshot, remote: Snapshot,
                baseline: Baseline? = null): Result {
        if (local.scope != scope.local || remote.scope != scope.remote ||
            (baseline != null && baseline.scope != scope)) return Result.Blocked(Block.WRONG_SCOPE)
        if (!local.complete || !remote.complete) return Result.Blocked(Block.INCOMPLETE)
        if (baseline != null) {
            if (stale(local,baseline.local) || stale(remote,baseline.remote))
                return Result.Blocked(Block.STALE)
            if (local.remapped(baseline.local) || remote.remapped(baseline.remote))
                return Result.Blocked(Block.REMAPPED)
        }
        val keys = LinkedHashSet<UUID>()
        keys.addAll(local.keys())
        keys.addAll(remote.keys())
        baseline?.let { keys.addAll(it.local.keys()) }
        if (keys.size > MAX_ITEMS) return Result.Blocked(Block.LIMIT)
        val rows = keys.sorted().map { key ->
            val l = local[key]
            val r = remote[key]
            Row(key,l,r,decide(mode,l,r,baseline?.local?.get(key),baseline?.remote?.get(key)))
        }
        return Result.Plan(scope,mode,local.generation,remote.generation,
            baseline?.local?.generation,baseline?.remote?.generation,rows)
    }

    private fun stale(now: Snapshot, previous: Snapshot): Boolean =
        now.generation < previous.generation ||
            (now.generation == previous.generation && !now.agrees(previous))

    private fun directed(mode: Mode, toLocal: Boolean, decision: Decision): Decision =
        if (mode == Mode.TWO_WAY || (toLocal && mode == Mode.REMOTE_TO_LOCAL) ||
            (!toLocal && mode == Mode.LOCAL_TO_REMOTE)) decision else Decision.REVIEW_DIRECTION

    private fun known(item: Item): Boolean = item.version != null && item.content != null
    private fun inconsistent(current: Item, previous: Item): Boolean =
        current.objectId != previous.objectId ||
            (current.version == previous.version && current.content != previous.content)

    private fun decide(mode: Mode, l: Item?, r: Item?, oldL: Item?, oldR: Item?): Decision {
        // Even complete absence is not an authenticated tombstone.
        if (l == null || r == null) {
            if (oldL != null || oldR != null) return Decision.REVIEW_MISSING
            val existing = l ?: r ?: return Decision.REVIEW_UNKNOWN
            if (!known(existing)) return Decision.REVIEW_UNKNOWN
            return if (l == null) directed(mode,true,Decision.REVIEW_NEW_LOCAL_COPY)
                   else directed(mode,false,Decision.REVIEW_NEW_REMOTE_COPY)
        }
        if (!known(l) || !known(r)) return Decision.REVIEW_UNKNOWN
        if (oldL != null && oldR != null &&
            (inconsistent(l,oldL) || inconsistent(r,oldR))) return Decision.REVIEW_CONFLICT
        if (l.content == r.content) return Decision.MATCHED_CONTENT
        if (oldL == null || oldR == null) return Decision.REVIEW_CONFLICT
        val localChanged = l.content != oldL.content
        val remoteChanged = r.content != oldR.content
        return when {
            localChanged && !remoteChanged -> directed(mode,false,Decision.REVIEW_REMOTE_UPDATE)
            !localChanged && remoteChanged -> directed(mode,true,Decision.REVIEW_LOCAL_UPDATE)
            else -> Decision.REVIEW_CONFLICT
        }
    }
}
