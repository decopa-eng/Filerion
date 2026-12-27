package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.text.Normalizer
import java.util.Locale

/** Frozen, bounded draft bytes for explicit separate-file export, never an in-place edit. */
internal class DraftExport private constructor(
    val name: String, val mime: String, val sourceId: String, private val payload: ByteArray
) {
    val bytes: Long get() = payload.size.toLong()
    fun open(): InputStream = ByteArrayInputStream(payload)

    companion object {
        private fun key(name: String): String = Normalizer.normalize(
            Normalizer.normalize(name, Normalizer.Form.NFKC).uppercase(Locale.ROOT),
            Normalizer.Form.NFKC).trimEnd(' ', '.')

        fun validName(name: String, original: String): Boolean =
            DestinationNamePolicy.rejection(name) == null && key(name) != key(original)

        fun suggestedName(original: String): String {
            val proposed = "edited-$original"
            if (validName(proposed, original)) return proposed
            return if (validName("edited-copy", original)) "edited-copy" else "edited-copy-2"
        }

        fun prepare(entry: DirectoryEntry, snapshot: DirectoryResult.Entries, draft: TextDraft,
                    candidate: String, name: String): DraftExport {
            if (!TextDraftPolicy.eligible(entry, snapshot) || !validName(name, entry.displayName))
                throw IOException("Draft export source or name rejected")
            val stats = draft.check(candidate)
            val body = candidate.toByteArray(Charsets.UTF_8)
            val payload = if (draft.bom) byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte()) + body else body
            if (payload.size != stats.bytes) throw IOException("Draft encoding mismatch")
            val mime = entry.mimeType ?: throw IOException("Missing draft MIME")
            if (!ExportPolicy.validMime(mime)) throw IOException("Unsupported draft MIME")
            return DraftExport(name, mime, entry.documentId, payload)
        }
    }
}
