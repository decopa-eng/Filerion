package com.decopa.filerion.core

/** Explicit, conservative external viewing policy; provider MIME is not content proof. */
object ExternalViewPolicy {
    private val types = setOf(
        "text/plain", "application/pdf", "image/jpeg", "image/png", "image/webp",
        "image/gif", "image/heic", "image/heif", "audio/mpeg", "audio/flac",
        "audio/ogg", "audio/wav", "audio/mp4", "video/mp4", "video/webm",
        "video/x-matroska", "application/msword", "application/vnd.ms-excel",
        "application/vnd.ms-powerpoint",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    )

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        entry.rawFileCandidate && entry.mimeType in types && DirectoryListing.containsUniqueRow(entry,listing)
}
