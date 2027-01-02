package com.decopa.filerion.core

/** Local-only root-level settings. Store one-way, domain-separated canonical
 * root fingerprints, not URI strings, paths, raw tokens or authority.
 * No locator resolution or automatic access. A provider may reuse an ID;
 * matching a canonical URI is not proof of a stable physical object.
 */
internal class RootViewPreset private constructor(
    private val byFingerprint: Map<String, WorkspaceViewPreset.View>
) {
    fun encode(): String = "1|" + byFingerprint.entries.joinToString("|") {
        it.key + ":" + it.value.order.name + ":" + it.value.type.name
    }

    /** All roots must be explicitly reopened at root level; no positional
     * fallback, partial application or duplicate root ambiguity. */
    fun <T : Any> match(tabs: List<ExplorerTab<T>>, identity: (T) -> String): WorkspaceViewPreset? {
        val keys = keys(tabs,identity) ?: return null
        if (keys.size != byFingerprint.size || keys.any { it !in byFingerprint }) return null
        return WorkspaceViewPreset.decode("1|" + keys.joinToString("|") {
            val view = byFingerprint.getValue(it)
            view.order.name + ":" + view.type.name
        })
    }

    companion object {
        private const val MAX_CHARS = 1024

        private fun <T : Any> keys(tabs: List<ExplorerTab<T>>, identity: (T) -> String): List<String>? {
            if (tabs.size !in 1..ExplorerTabs.MAX_TABS || tabs.any { it.trail.depth != 0 }) return null
            val keys = tabs.map { MergeSourceExclusion.fingerprint("FILERION-LOCAL-ROOT-VIEW-1\n" + identity(it.root)) }
            return keys.takeIf { it.toSet().size == it.size }
        }

        fun <T : Any> capture(tabs: List<ExplorerTab<T>>, identity: (T) -> String): RootViewPreset? {
            val keys = keys(tabs,identity) ?: return null
            return RootViewPreset(keys.zip(tabs.map { WorkspaceViewPreset.View(it.order,it.type) }).toMap())
        }

        /** Absence is not corruption. Never turn an invalid stored record
         * into a normal missing preference or silently apply a fallback. */
        fun readStored(value: String?): RootViewPreset? {
            if (value == null) return null
            return decode(value) ?: throw java.io.IOException("Invalid stored view preferences")
        }

        fun decode(value: String): RootViewPreset? {
            if (value.length !in 3..MAX_CHARS) return null
            val fields = value.split('|')
            if (fields.firstOrNull() != "1" || fields.size !in 2..ExplorerTabs.MAX_TABS+1) return null
            val entries = LinkedHashMap<String,WorkspaceViewPreset.View>()
            for (field in fields.drop(1)) {
                val parts = field.split(':')
                if (parts.size != 3 || !MergeSourceExclusion.validFingerprint(parts[0]) ||
                    parts[0] in entries) return null
                val order = EntryOrder.entries.firstOrNull { it.name == parts[1] } ?: return null
                val type = EntryFilter.entries.firstOrNull { it.name == parts[2] } ?: return null
                entries[parts[0]] = WorkspaceViewPreset.View(order,type)
            }
            return RootViewPreset(entries)
        }
    }
}
