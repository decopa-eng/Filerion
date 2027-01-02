package com.decopa.filerion.core

/** A display name is never an object locator. Unknown metadata remains null. */
data class DirectoryEntry(
    val documentId: String,
    val displayName: String,
    val mimeType: String?,
    val sizeBytes: Long?,
    val modifiedMillis: Long?,
    /** Provider observation: true = virtual representation only, false =
     * virtual flag absent in an observed nonnegative flags value, null =
     * capability unknown. Neither false nor null proves readable bytes. */
    val virtualDocument: Boolean? = null,
    /** Advisory listing-time provider flags, never a mutation contract. */
    val providerHints: ProviderFlagHints? = null
) {
    init {
        require(documentId.isNotBlank() && documentId.length <= 4096)
        require(displayName.isNotEmpty() && displayName.length <= 4096)
        require(mimeType == null || (mimeType.isNotBlank() && mimeType.length <= 256))
        require(sizeBytes == null || sizeBytes >= 0)
        require(modifiedMillis == null || modifiedMillis >= 0)
    }
    val isDirectory: Boolean get() = mimeType == "vnd.android.document/directory"
    val rawFileCandidate: Boolean get() = !isDirectory && virtualDocument != true

    /** Metadata agreement only; neither a stable content version nor read authority.
     * Previously unknown optional fields may become known during revalidation. */
    internal fun matchesKnownMetadata(actual: DirectoryEntry): Boolean =
        documentId == actual.documentId && displayName == actual.displayName &&
            mimeType == actual.mimeType &&
            (sizeBytes == null || sizeBytes == actual.sizeBytes) &&
            (modifiedMillis == null || modifiedMillis == actual.modifiedMillis) &&
            (virtualDocument == null || virtualDocument == actual.virtualDocument)
}

enum class ListingFailure { DENIED, CANCELLED, UNAVAILABLE, INVALID_PROVIDER_DATA }

/** Exact provider namespace of a listing observation. Not a physical
 * identity, stable content version, grant or current containment proof. */
data class TreeListingIdentity(val authority: String,val rootId: String,
                               val folderId: String,val parentId: String) {
    init {
        require(authority.isNotBlank() && authority.length <= 256)
        require(listOf(rootId,folderId,parentId).all { it.isNotBlank() && it.length <= 4096 })
        require(if (folderId == rootId) parentId == rootId else folderId != parentId)
    }
    internal fun matchesFolder(authority: String?,rootId: String,folderId: String): Boolean =
        this.authority == authority && this.rootId == rootId && this.folderId == folderId
}

sealed interface DirectoryResult {
    data class Entries(val entries: List<DirectoryEntry>, val complete: Boolean,
                       val treeIdentity: TreeListingIdentity? = null) : DirectoryResult {
        internal fun belongsTo(authority: String?,rootId: String,folderId: String): Boolean =
            treeIdentity?.matchesFolder(authority,rootId,folderId) == true
    }
    data class Failure(val reason: ListingFailure) : DirectoryResult
}

/** UI admission for an already observed listing, not a provider or grant operation.
 * A denial in an earlier delivery of the same request cannot be replaced by old rows.
 * The caller must first validate the request epoch and exact tab context. */
internal fun admitListingDelivery(observed: DirectoryResult, rootGranted: Boolean,
                                  earlier: DirectoryResult? = null): DirectoryResult {
    val denied = DirectoryResult.Failure(ListingFailure.DENIED)
    return if (!rootGranted || earlier == denied || observed == denied) denied else observed
}

/** Bounded root-only enumeration. Extra rows establish partial coverage; duplicates fail closed. */
object DirectoryListing {
    const val MAX_ENTRIES = 512

    /** Exact observed object, not an equivalent copy or ambiguous document
     * ID. Partial listings may admit an individually observed unique row;
     * this does not assert uniqueness outside the observed listing. */
    internal fun containsUniqueRow(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean {
        if (listing.entries.size > MAX_ENTRIES) return false
        var matched = false
        for (row in listing.entries) {
            if (row.documentId != entry.documentId) continue
            if (matched || row !== entry) return false
            matched = true
        }
        return matched
    }

    fun collect(rows: Sequence<DirectoryEntry>, limit: Int = MAX_ENTRIES,
                cancelled: () -> Boolean = { false }): DirectoryResult {
        require(limit in 1..MAX_ENTRIES)
        val items = ArrayList<DirectoryEntry>(limit)
        val seen = HashSet<String>()
        val iterator = rows.iterator()
        while (true) {
            if (cancelled()) return DirectoryResult.Failure(ListingFailure.CANCELLED)
            val hasNext = iterator.hasNext()
            if (cancelled()) return DirectoryResult.Failure(ListingFailure.CANCELLED)
            if (!hasNext) return DirectoryResult.Entries(java.util.Collections.unmodifiableList(items), true)
            val row = iterator.next()
            if (cancelled()) return DirectoryResult.Failure(ListingFailure.CANCELLED)
            if (!seen.add(row.documentId)) return DirectoryResult.Failure(ListingFailure.INVALID_PROVIDER_DATA)
            if (items.size == limit) return DirectoryResult.Entries(java.util.Collections.unmodifiableList(items), false)
            items.add(row)
        }
    }
}
