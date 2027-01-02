package com.decopa.filerion.core

/** Initial bounded single-file export; no directory or unknown representation. */
internal object ExportPolicy {
    const val MAX_BYTES = 32L * 1024 * 1024
    /** Same restricted ASCII grammar as the original pattern; scan without
     * constructing a regular-expression matcher for each listing row. */
    fun validMime(mime: String): Boolean {
        if (mime.length !in 3..256 || mime.equals("vnd.android.document/directory",ignoreCase=true))
            return false
        var slash = false
        for (i in mime.indices) {
            val c = mime[i]
            if (c == '/') {
                if (slash || i == 0 || i == mime.lastIndex) return false
                slash = true
            } else if (c !in 'A'..'Z' && c !in 'a'..'z' && c !in '0'..'9' &&
                c !in "!#$&^_.+-") return false
        }
        return slash
    }
    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        DirectoryListing.containsUniqueRow(entry,listing) && entry.rawFileCandidate &&
            entry.mimeType?.let(::validMime) == true &&
            DestinationNamePolicy.rejection(entry.displayName) == null &&
            (entry.sizeBytes == null || entry.sizeBytes <= MAX_BYTES)
}

/** Retain the exact observed grant scope across the one-shot destination
 * picker. Never infer authority from stage ownership or the destination grant.
 * This checks current permissions, not stable source versions or provider leases. */
internal class ExportSourceScope<T : Any> private constructor(
    val root: T, val parentId: String?, private val rows: List<DirectoryEntry>,
    val treeIdentity: TreeListingIdentity?
) {
    val size: Int get() = rows.size
    val singleId: String? get() = rows.singleOrNull()?.documentId
    fun containsOnly(id: String): Boolean = singleId == id
    fun allGranted(granted: (T,String?,DirectoryEntry) -> Boolean): Boolean =
        rows.all { granted(root,parentId,it) }

    /** Prepare exact scopes from the retained listing, not a newly guessed
     * folder or display label. Unbound synthetic observations cannot be
     * admitted by the Android publication adapter. */
    internal fun observedScopes(authority: String?,rootId: String): List<TreeReadScope>? {
        val listing = treeIdentity ?: return null
        return rows.map { row ->
            TreeReadScope.observedRow(authority,rootId,row.documentId,parentId,listing)
                ?: return null
        }
    }

    companion object {
        fun <T : Any> capture(root: T,parentId: String?,rows: List<DirectoryEntry>,
                              snapshot: DirectoryResult.Entries): ExportSourceScope<T> {
            require(rows.size in 1..65 && rows.map { it.documentId }.toSet().size == rows.size &&
                rows.all { !it.isDirectory && DirectoryListing.containsUniqueRow(it,snapshot) })
            return ExportSourceScope(root,parentId,rows.toList(),snapshot.treeIdentity)
        }
    }
}

/** Exact canonical document identity exclusion, not physical alias detection.
 * Retain a sorted-set commitment in the journal, never raw provider IDs. */
internal class MergeSourceExclusion private constructor(fingerprints: List<String>, minimum: Int) {
    constructor(fingerprints: List<String>) : this(fingerprints,2)
    private val sorted = fingerprints.sorted()
    init {
        require(sorted.size in minimum..65 && sorted.toSet().size == sorted.size &&
            sorted.all(::validFingerprint))
    }
    val count: Int get() = sorted.size
    val commitment = fingerprint("FILERION-MERGE-SOURCES-1\n"+sorted.joinToString("\n"))
    fun excludes(target: String): Boolean = target in sorted
    companion object {
        /** Reuse the journal's exclusion-set commitment for a single prior
         * export target. Ordinary merge callers still require 2..65 sources. */
        fun forRecoveryTarget(target: String): MergeSourceExclusion =
            MergeSourceExclusion(listOf(target),1)

        fun forVirtualSource(source: String): MergeSourceExclusion =
            MergeSourceExclusion(listOf(source),1)

        fun validFingerprint(value: String): Boolean =
            value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }
        fun fingerprint(canonical: String): String =
            java.security.MessageDigest.getInstance("SHA-256")
                .digest(canonical.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}

/** Reserve a distinct Android request code for each explicit picker launch
 * within an Activity (folder, export or comparison), including failed launches.
 * Save only the next unused integer on recreation; never restore pending
 * authority. Exhaustion fails closed rather than reusing codes. */
internal class ExportRequestCodes(next: Int = FIRST) {
    private var nextCode = next.takeIf { it in FIRST..LAST+1 } ?: LAST+1
    private var pending: Int? = null
    val nextUnused: Int get() = nextCode

    fun allocate(): Int? {
        if (pending != null || nextCode > LAST) return null
        val code = nextCode
        nextCode++
        pending = code
        return code
    }

    fun consume(code: Int): Boolean {
        if (pending != code) return false
        pending = null
        return true
    }

    fun clear() { pending = null }

    companion object {
        const val FIRST = 102
        const val LAST = 65535
        fun isExportCode(code: Int): Boolean = code in FIRST..LAST
    }
}

/** Main-thread, activity-instance-only, single-consumption picker handoff. */
internal class ExportPickerSession<T : Any, R : Any> {
    private var pending: T? = null
    private var ready: Pair<T, R>? = null
    val busy: Boolean get() = pending != null || ready != null
    fun begin(value: T): Boolean {
        if (busy) return false
        pending = value
        return true
    }
    /** Null result consumes a cancellation; duplicates and unsolicited results are ignored. */
    fun receive(result: R?): Boolean {
        val value = pending ?: return false
        pending = null
        if (result != null) ready = value to result
        return true
    }
    fun take(): Pair<T, R>? = ready.also { ready = null }
    fun clear() { pending = null; ready = null }
}
