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
                c !in "!#    private val mimePattern = Regex("[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+-]+")
    fun validMime(mime: String): Boolean =
        mime.length in 3..256 && mimePattern.matches(mime) && !mime.equals("vnd.android.document/directory", ignoreCase = true)^_.+-") return false
        }
        return slash
    }
    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        listing.entries.any { it === entry } && !entry.isDirectory &&
            entry.mimeType?.let(::validMime) == true &&
            DestinationNamePolicy.rejection(entry.displayName) == null &&
            (entry.sizeBytes == null || entry.sizeBytes <= MAX_BYTES)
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
