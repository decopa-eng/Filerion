package com.decopa.filerion.core

import java.io.IOException

/** Explicit typed representation, not original file bytes or a MIME guess.
 * Only exact concrete supported offers; no wildcard or silent conversion. */
internal object VirtualRepresentation {
    private val names = mapOf(
        "application/pdf" to "virtual-export.pdf",
        "text/plain" to "virtual-export.txt",
        "text/csv" to "virtual-export.csv",
        "image/png" to "virtual-export.png",
        "image/jpeg" to "virtual-export.jpg",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "virtual-export.docx",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "virtual-export.xlsx",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "virtual-export.pptx"
    )
    const val MAX_OFFERS = 64

    fun offered(types: Array<String>?): List<String> {
        if (types == null) return emptyList()
        if (types.size > MAX_OFFERS || types.any { !ExportPolicy.validMime(it) })
            throw IOException("Invalid typed representation offers")
        return types.filter { it in names }.distinct().sorted()
    }

    fun name(mime: String): String = names[mime] ?: throw IOException("Unsupported typed representation")

    fun requireOffered(mime: String,types: Array<String>?) {
        if (mime !in offered(types)) throw IOException("Typed representation no longer offered")
    }
}
