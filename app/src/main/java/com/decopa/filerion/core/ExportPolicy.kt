package com.decopa.filerion.core

/** Initial bounded single-file export; no directory or unknown representation. */
internal object ExportPolicy {
    const val MAX_BYTES = 32L * 1024 * 1024
    private val mimePattern = Regex("[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+-]+")
    fun validMime(mime: String): Boolean =
        mime.length in 3..256 && mimePattern.matches(mime) && !mime.equals("vnd.android.document/directory", ignoreCase = true)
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
