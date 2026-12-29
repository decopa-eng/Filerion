package com.decopa.filerion.core

/** Strict, bounded GNU-style SHA-256 manifest subset for one already observed file.
 * No path resolution, stream opening, provider lookup, mutation or provenance claim. */
internal object ChecksumManifest {
    const val MAX_CHARS = 8192
    const val MAX_ROWS = 32
    const val MAX_EXPORT_BYTES = 66 + DestinationNamePolicy.MAX_UTF8_BYTES + 1
    enum class Outcome { INVALID, NOT_LISTED, MATCH, MISMATCH }

    /** Only a distinct, exact observed same-folder file. The filename is an
     * admission hint, not content proof; never resolve a path in the manifest. */
    fun importEligible(manifest: DirectoryEntry, source: DirectoryEntry,
                       snapshot: DirectoryResult.Entries): Boolean {
        if (!snapshot.complete || manifest.documentId == source.documentId ||
            !FileChecksum.eligible(source,snapshot) ||
            !DirectoryListing.containsUniqueRow(manifest,snapshot) ||
            DestinationNamePolicy.rejection(manifest.displayName) != null ||
            manifest.mimeType !in setOf("text/plain","application/octet-stream") ||
            (manifest.sizeBytes != null && manifest.sizeBytes !in 1L..TextDraftPolicy.MAX_BYTES.toLong()))
            return false
        val name = manifest.displayName
        val named = name.endsWith(".sha256",ignoreCase=true) ||
            name.endsWith(".sha256.txt",ignoreCase=true) ||
            (name.endsWith(").txt",ignoreCase=true) && name.lastIndexOf(" (").let { at ->
                at >= 0 && name.substring(0,at).endsWith(".sha256",ignoreCase=true) &&
                    name.substring(at+2,name.length-5).let { digits ->
                        digits.length in 1..10 && digits.first() in '1'..'9' && digits.all { it in '0'..'9' }
                    }
            })
        return named && snapshot.entries.count {
            DestinationNamePolicy.key(it.displayName) == DestinationNamePolicy.key(name)
        } == 1
    }

    /** Strict complete UTF-8, never compare a sanitized/truncated preview.
     * Reuse the bounded draft reader (64 KiB); grammar caps remain 8192
     * characters and 32 rows. No file access beyond the supplied stream. */
    fun compareFile(observed: StagedCopyEvidence, source: DirectoryEntry, manifest: DirectoryEntry,
                    snapshot: DirectoryResult.Entries, observedSize: Long?,
                    open: () -> java.io.InputStream, cancelled: () -> Boolean = { false }): Outcome {
        if (!importEligible(manifest,source,snapshot) || generate(observed,source,snapshot) == null ||
            (manifest.sizeBytes != null && manifest.sizeBytes != observedSize))
            return Outcome.INVALID
        val draft = TextDraftPolicy.read(open,observedSize,cancelled)
        return if (draft.bom) Outcome.INVALID else compare(observed,source,snapshot,draft.original)
    }

    /** Emit only a manifest that this same strict basename policy accepts.
     * This is an already observed content digest, not a fresh read or signature. */
    fun generate(observed: StagedCopyEvidence, entry: DirectoryEntry,
                 snapshot: DirectoryResult.Entries): String? {
        if (DestinationNamePolicy.rejection(entry.displayName) != null) return null
        val record = observed.sha256 + " *" + entry.displayName + "\n"
        return record.takeIf { compare(observed,entry,snapshot,it) == Outcome.MATCH }
    }

    fun compare(observed: StagedCopyEvidence, entry: DirectoryEntry,
                snapshot: DirectoryResult.Entries, input: String): Outcome {
        if (!FileChecksum.eligible(entry,snapshot) ||
            DestinationNamePolicy.rejection(entry.displayName) != null ||
            input.isEmpty() || input.length > MAX_CHARS) return Outcome.INVALID
        // A basename manifest cannot distinguish two provider objects with the
        // same portable name. A partial listing cannot establish uniqueness.
        if (!snapshot.complete || observed.bytes > FileChecksum.MAX_BYTES ||
            (entry.sizeBytes != null && entry.sizeBytes != observed.bytes)) return Outcome.INVALID
        val selectedKey = DestinationNamePolicy.key(entry.displayName)
        val ids = HashSet<String>()
        var selectedNames = 0
        for (row in snapshot.entries) {
            if (!ids.add(row.documentId)) return Outcome.INVALID
            if (DestinationNamePolicy.key(row.displayName) == selectedKey && ++selectedNames > 1)
                return Outcome.INVALID
        }
        // Only LF or CRLF record terminators; reject blank/interior malformed rows.
        val lines = input.split('\n')
        val count = if (lines.last().isEmpty()) lines.size-1 else lines.size
        if (count !in 1..MAX_ROWS) return Outcome.INVALID
        val names = HashSet<String>()
        var matched: Boolean? = null
        for (i in 0 until count) {
            val raw = lines[i]
            val line = if (i < lines.lastIndex && raw.endsWith('\r')) raw.dropLast(1) else raw
            // GNU text marker "  " or binary marker " *", not escaped paths.
            if (line.length < 67 || line[64] != ' ' ||
                (line[65] != ' ' && line[65] != '*')) return Outcome.INVALID
            val same = FileChecksum.matches(observed,line.substring(0,64)) ?: return Outcome.INVALID
            val name = line.substring(66)
            if (DestinationNamePolicy.rejection(name) != null ||
                !names.add(DestinationNamePolicy.key(name))) return Outcome.INVALID
            if (name == entry.displayName) matched = same
        }
        return when (matched) {
            true -> Outcome.MATCH
            false -> Outcome.MISMATCH
            null -> Outcome.NOT_LISTED
        }
    }

    // Bound editor text without truncating invalid input into a valid manifest.
    fun overflowReplacement(remaining: Int, inserted: Int): String? {
        require(remaining in 0..MAX_CHARS+1 && inserted >= 0)
        if (inserted <= MAX_CHARS-remaining) return null
        // A visible backslash is invalid in every field of this grammar.
        return if (remaining <= MAX_CHARS) "\\" else ""
    }
}
