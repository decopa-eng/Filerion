package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.InputStream

/** Fixed inert UTF-8 templates, not user-supplied programs, paths or provider authority.
 * The exact displayed content is staged; a separate one-shot picker grants a target. */
internal enum class TextTemplate(val suggestedName: String, val mime: String, val content: String) {
    EMPTY("new.txt","text/plain",""),
    MARKDOWN("new.md","text/markdown","# Title\n"),
    JSON("new.json","application/json","{}\n");

    private val payload = content.toByteArray(Charsets.UTF_8)
    val bytes: Long get() = payload.size.toLong()

    init {
        require(DestinationNamePolicy.rejection(suggestedName) == null && ExportPolicy.validMime(mime))
        require(TextDraftPolicy.check(content,false,false).bytes.toLong() == bytes)
    }

    fun open(): InputStream = ByteArrayInputStream(payload)
}
