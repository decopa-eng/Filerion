package com.decopa.filerion.core

import java.io.IOException

/** Names and declared ZIP metadata only, not OOXML parsing, validation,
 * active-content detection, document rendering or fidelity evidence. */
internal object OfficePackagePreview {
    enum class Kind(val extension: String, val mime: String, val mainPart: String, val root: String) {
        DOCX(".docx","application/vnd.openxmlformats-officedocument.wordprocessingml.document","word/document.xml","word/"),
        XLSX(".xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","xl/workbook.xml","xl/"),
        PPTX(".pptx","application/vnd.openxmlformats-officedocument.presentationml.presentation","ppt/presentation.xml","ppt/")
    }

    data class Layout(val kind: Kind, val members: Int, val fileMembers: Int,
                      val relationshipParts: Int, val mediaParts: Int,
                      val embeddingParts: Int, val namedVbaParts: Int)

    fun kind(entry: DirectoryEntry, listing: DirectoryResult.Entries): Kind? {
        if (!FileChecksum.eligible(entry,listing) ||
            (entry.sizeBytes != null && entry.sizeBytes !in 22L..ZipMetadataIndex.MAX_ARCHIVE)) return null
        return Kind.entries.firstOrNull {
            entry.mimeType == it.mime && entry.displayName.endsWith(it.extension,ignoreCase=true)
        }
    }

    fun inspect(kind: Kind, members: List<ZipMember>, cancelled: () -> Boolean = { false }): Layout {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        check()
        if (members.size > ZipMetadataIndex.MAX_ENTRIES) throw IOException("Office package entry bound")
        val names = HashSet<String>()
        val required = setOf("[Content_Types].xml","_rels/.rels",kind.mainPart)
        val observed = HashSet<String>()
        var files = 0
        var relationships = 0
        var media = 0
        var embedded = 0
        var vba = 0
        for (member in members) {
            check()
            val name = member.name
            if (!names.add(name)) throw IOException("Duplicate package member")
            if (member.directory) continue
            files++
            if (name in required && member.bytes > 0) observed.add(name)
            // Reject conflicting conventional main-part markers, even empty ones.
            if (Kind.entries.any { it != kind && it.mainPart == name })
                throw IOException("Conflicting Office package markers")
            if (name.endsWith(".rels",ignoreCase=true)) relationships++
            if (name.startsWith(kind.root+"media/")) media++
            if (name.startsWith(kind.root+"embeddings/")) embedded++
            if (name.substringAfterLast('/').equals("vbaProject.bin",ignoreCase=true)) vba++
        }
        if (observed != required) throw IOException("Missing conventional Office package markers")
        check()
        return Layout(kind,members.size,files,relationships,media,embedded,vba)
    }
}
