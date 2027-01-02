package com.decopa.filerion.core

import java.text.Normalizer
import java.util.Locale

enum class NameRejection { EMPTY, INVALID_CHARACTER, EDGE, NON_CANONICAL, RESERVED, TOO_LONG }

sealed interface DestinationNamePlan {
    data class Invalid(val reason: NameRejection) : DestinationNamePlan
    data object IncompleteListing : DestinationNamePlan
    data class AvailableInSnapshot(val exactName: String) : DestinationNamePlan
    data class Conflict(val suggestedName: String?) : DestinationNamePlan
}

/**
 * Conservative portable destination-name preflight, not a filesystem capability.
 * Never changes the requested name silently; a suggestion requires a new decision.
 * Snapshot availability is advisory, never proof of exclusive creation or authorization.
 */
object DestinationNamePolicy {
    const val MAX_UTF8_BYTES = 255
    const val MAX_SUGGESTIONS = 32
    private val reserved = setOf("CON", "PRN", "AUX", "NUL", "CONIN$", "CONOUT$") +
        (1..9).flatMap { listOf("COM$it", "LPT$it") }

    private fun compatibility(name: String): String = Normalizer.normalize(name, Normalizer.Form.NFKC)
    internal fun key(name: String): String =
        compatibility(compatibility(name).uppercase(Locale.ROOT)).trimEnd(' ', '.')

    private fun forbidden(name: String): Boolean {
        var offset = 0
        while (offset < name.length) {
            val cp = name.codePointAt(offset)
            val type = Character.getType(cp)
            if (cp in 0xD800..0xDFFF || Character.isISOControl(cp) ||
                type == Character.FORMAT.toInt() || type == Character.LINE_SEPARATOR.toInt() ||
                type == Character.PARAGRAPH_SEPARATOR.toInt() ||
                (cp < 128 && cp.toChar() in "/\\:<>|\"?*")) return true
            offset += Character.charCount(cp)
        }
        return false
    }

    private fun badEdge(name: String): Boolean =
        name.isEmpty() || name.first().isWhitespace() || name.last().isWhitespace() ||
            name.last() == '.' || Character.isSpaceChar(name.first()) || Character.isSpaceChar(name.last())

    fun rejection(name: String): NameRejection? {
        if (name.isEmpty()) return NameRejection.EMPTY
        // A valid UTF-8 name cannot have more UTF-16 units than its byte budget.
        if (name.length > MAX_UTF8_BYTES) return NameRejection.TOO_LONG
        if (forbidden(name)) return NameRejection.INVALID_CHARACTER
        if (name.toByteArray(Charsets.UTF_8).size > MAX_UTF8_BYTES) return NameRejection.TOO_LONG
        if (!Normalizer.isNormalized(name, Normalizer.Form.NFC)) return NameRejection.NON_CANONICAL
        val compatible = compatibility(name)
        if (forbidden(compatible)) return NameRejection.INVALID_CHARACTER
        if (badEdge(name) || badEdge(compatible)) return NameRejection.EDGE
        if (key(name).substringBefore('.').trimEnd(' ') in reserved) return NameRejection.RESERVED
        return null
    }

    fun plan(requested: String, listing: DirectoryResult.Entries): DestinationNamePlan {
        rejection(requested)?.let { return DestinationNamePlan.Invalid(it) }
        if (!listing.complete || listing.entries.size > DirectoryListing.MAX_ENTRIES ||
            listing.entries.map { it.documentId }.toSet().size != listing.entries.size) {
            return DestinationNamePlan.IncompleteListing
        }
        val occupied = listing.entries.mapTo(HashSet()) { key(it.displayName) }
        if (key(requested) !in occupied) return DestinationNamePlan.AvailableInSnapshot(requested)
        val extensionAt = requested.lastIndexOf('.').takeIf { it > 0 } ?: requested.length
        val stem = requested.substring(0, extensionAt)
        val extension = requested.substring(extensionAt)
        for (index in 1..MAX_SUGGESTIONS) {
            val candidate = "$stem ($index)$extension"
            if (rejection(candidate) == null && key(candidate) !in occupied) {
                return DestinationNamePlan.Conflict(candidate)
            }
        }
        return DestinationNamePlan.Conflict(null)
    }
}
