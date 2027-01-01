package com.decopa.filerion.core

import java.security.MessageDigest

/** Bounded local view preferences, not persistent location or authorization.
 * Hash exact UTF-16 code units with lengths so opaque IDs cannot alias by
 * separators or Unicode replacement. No raw names, paths or URI strings. */
internal class FolderViewSettings private constructor(
    private val values: Map<String,WorkspaceViewPreset.View>
) {
    fun get(identity: String): WorkspaceViewPreset.View? = values[identity]
    fun with(identity: String,view: WorkspaceViewPreset.View): FolderViewSettings? {
        if (!MergeSourceExclusion.validFingerprint(identity) ||
            (identity !in values && values.size >= MAX_FOLDERS)) return null
        return FolderViewSettings(values + (identity to view))
    }
    fun without(identity: String) = FolderViewSettings(values - identity)
    fun encode(): String = "1"+values.toSortedMap().entries.joinToString("") {
        "|"+it.key+":"+it.value.order.name+":"+it.value.type.name
    }

    companion object {
        const val MAX_FOLDERS = 64
        private const val MAX_CHARS = 8192
        fun empty() = FolderViewSettings(emptyMap())

        fun identity(root: String,trail: FolderTrail): String {
            require(root.isNotBlank() && root.length <= 65536)
            val digest = MessageDigest.getInstance("SHA-256")
            fun number(value: Int) {
                for (shift in 24 downTo 0 step 8) digest.update((value ushr shift).toByte())
            }
            fun part(value: String) {
                number(value.length)
                for (ch in value) {
                    digest.update((ch.code ushr 8).toByte())
                    digest.update(ch.code.toByte())
                }
            }
            part("FILERION-FOLDER-VIEW-1")
            part(root)
            number(trail.depth)
            for (index in 0 until trail.depth) part(requireNotNull(trail.frameAt(index)).documentId)
            return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        }

        fun decode(value: String): FolderViewSettings? {
            if (value.length !in 1..MAX_CHARS) return null
            val parts = value.split('|')
            if (parts.firstOrNull() != "1" || parts.size > MAX_FOLDERS+1) return null
            val entries = LinkedHashMap<String,WorkspaceViewPreset.View>()
            for (field in parts.drop(1)) {
                val row = field.split(':')
                if (row.size != 3 || !MergeSourceExclusion.validFingerprint(row[0]) ||
                    row[0] in entries) return null
                val order = EntryOrder.entries.firstOrNull { it.name == row[1] } ?: return null
                val type = EntryFilter.entries.firstOrNull { it.name == row[2] } ?: return null
                entries[row[0]] = WorkspaceViewPreset.View(order,type)
            }
            return FolderViewSettings(entries)
        }
    }
}
