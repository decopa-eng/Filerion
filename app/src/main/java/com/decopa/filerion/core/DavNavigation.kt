package com.decopa.filerion.core

import java.util.Collections

/** Main-thread-confined navigation state, fixed to a user-selected HTTPS origin
 * and root. Only Load.read is intended for a worker. Tokens are identity-based;
 * stale results cannot publish. No network, persistence, or authorization in state.
 */
internal class DavNavigation private constructor(
    private val endpoint: HttpsEndpoint, private val root: List<String>
) {
    companion object {
        private fun <T> frozen(values: List<T>): List<T> =
            Collections.unmodifiableList(ArrayList(values))

        fun start(endpoint: HttpsEndpoint, root: List<String>): DavNavigation? {
            if (root.size > 32) return null
            val path = frozen(root)
            if (endpoint.resource(path,true) == null) return null
            return DavNavigation(endpoint,path)
        }
    }

    internal class Load internal constructor(internal val endpoint: HttpsEndpoint,
                                            val path: List<String>) {
        fun read(client: DavFolderClient, credential: DavBasicCredential? = null,
                 cancelled: () -> Boolean = { false }): Loaded {
            val listing = if (credential == null) client.list(endpoint,path,cancelled)
                else client.listAuthenticated(endpoint,path,credential,cancelled)
            return Loaded(this,listing)
        }
    }

    internal class Loaded internal constructor(internal val ticket: Load,
                                               internal val listing: DavListing)

    internal class View internal constructor(val path: List<String>, val listing: DavListing)

    private var path = root
    private var pending: Load? = null
    private var visible: View? = null
    private var closed = false
    val depth: Int get() = path.size-root.size
    val loading: Boolean get() = pending != null
    val current: View? get() = visible

    private fun begin(target: List<String>): Load? {
        if (closed || target.size < root.size || target.take(root.size) != root ||
            endpoint.resource(target,true) == null) return null
        visible = null
        return Load(endpoint,frozen(target)).also { pending = it }
    }

    /** Refresh can supersede any pending request. It reloads the last confirmed path. */
    fun refresh(): Load? = begin(path)

    fun enter(view: View, entry: DavEntry): Load? {
        if (closed || pending != null || visible !== view || !view.listing.complete || !entry.collection ||
            view.listing.entries.none { it === entry } || path.size >= 32) return null
        val target = path + entry.name
        if (endpoint.resource(target,true) != entry.resource) return null
        return begin(target)
    }

    /** Breadcrumb index is relative to the selected root, never an arbitrary path. */
    fun ancestor(relativeDepth: Int): Load? {
        if (closed || pending != null || relativeDepth !in 0 until depth) return null
        return begin(path.take(root.size+relativeDepth))
    }

    fun up(): Load? = ancestor(depth-1)

    private fun validated(ticket: Load, listing: DavListing): DavListing? {
        if (listing.failed !in 0..512 || listing.entries.size > 512 ||
            listing.entries.size+listing.failed > 512) return null
        val rows = frozen(listing.entries)
        val names = HashSet<String>()
        val resources = HashSet<java.net.URI>()
        for (row in rows) {
            val expected = endpoint.resource(ticket.path+row.name,row.collection) ?: return null
            if (expected != row.resource || !names.add(DestinationNamePolicy.key(row.name)) ||
                !resources.add(row.resource) ||
                (row.collection && (row.bytes != null || row.strongTag != null)) ||
                (row.strongTag != null && !DavEntityTag.strong(row.strongTag)) ||
                (row.bytes?.let { it < 0 } == true)) return null
        }
        return DavListing(rows,listing.failed)
    }

    /** Commit path only on a matching successful worker result. On malformed data,
     * retain last confirmed path but no active selection; refresh is still possible.
     */
    fun accept(result: Loaded): Boolean {
        if (closed || pending !== result.ticket) return false
        pending = null
        val listing = validated(result.ticket,result.listing) ?: return false
        path = result.ticket.path
        visible = View(path,listing)
        return true
    }

    fun fail(ticket: Load): Boolean {
        if (closed || pending !== ticket) return false
        pending = null
        visible = null
        return true
    }

    /** UI preflight only. Worker must still use the importer and cancellation checks. */
    fun canRead(view: View, entry: DavEntry): Boolean =
        !closed && pending == null && visible === view && view.listing.complete && !entry.collection &&
            view.listing.entries.any { it === entry } && DavEntityTag.strong(entry.strongTag) &&
            entry.bytes?.let { it in 0..DavFileImporter.MAX_BYTES } == true

    /** Each read attempt consumes the observed selection, including failures. */
    fun consumeRead(view: View, entry: DavEntry): Boolean {
        if (!canRead(view,entry)) return false
        visible = null
        return true
    }

    fun close() {
        closed = true
        pending = null
        visible = null
        path = root
    }
}
