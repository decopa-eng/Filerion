package com.decopa.filerion.core

import java.io.IOException
import java.io.InterruptedIOException
import java.security.MessageDigest
import java.util.Base64

/** Local, explicitly saved references. Root and each observed folder identity
 * plus exact name are hashed; only a bounded display label is stored in clear
 * representation. No raw provider IDs, URI grants or name fallback. */
internal class PinnedFolders private constructor(private val pins: List<Pin>) {
    data class Pin internal constructor(val root: String,val steps: List<String>,val label: String)
    data class Observation(val trail: FolderTrail,val listing: DirectoryResult.Entries) {
        fun grantsPresent(granted: (FolderTrail) -> Boolean): Boolean =
            (0..trail.depth).all { granted(requireNotNull(trail.ancestor(it))) }
    }

    fun forRoot(root: String): List<Pin> = pins.filter { it.root == rootKey(root) }
    fun with(pin: Pin): PinnedFolders? {
        if (!valid(pin)) return null
        val previous = pins.indexOfFirst { it.root == pin.root && it.steps == pin.steps }
        if (previous < 0 && pins.size >= MAX_PINS) return null
        val frozen = pin.copy(steps=java.util.Collections.unmodifiableList(ArrayList(pin.steps)))
        val next = pins.toMutableList()
        if (previous < 0) next.add(frozen) else next[previous] = frozen
        return PinnedFolders(next.toList())
    }
    fun without(pin: Pin) = PinnedFolders(pins.filterNot { it == pin })
    fun encode(): String = "1"+pins.joinToString("") {
        "|"+it.root+":"+it.steps.joinToString(",")+":"+
            Base64.getUrlEncoder().withoutPadding().encodeToString(it.label.toByteArray(Charsets.UTF_8))
    }

    companion object {
        const val MAX_PINS = 16
        const val MAX_DEPTH = 16
        const val MAX_MILLIS = 8000L
        private const val MAX_LABEL = 80
        private const val MAX_CHARS = 32768
        fun empty() = PinnedFolders(emptyList())

        private fun fingerprint(vararg parts: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            for (part in parts) {
                for (shift in 24 downTo 0 step 8) digest.update((part.length ushr shift).toByte())
                for (ch in part) {
                    digest.update((ch.code ushr 8).toByte())
                    digest.update(ch.code.toByte())
                }
            }
            val hex = "0123456789abcdef"
            return buildString(64) {
                for (b in digest.digest()) {
                    val v = b.toInt() and 255
                    append(hex[v ushr 4]); append(hex[v and 15])
                }
            }
        }
        private fun rootKey(root: String): String {
            require(root.isNotBlank() && root.length <= 65536)
            return fingerprint("FILERION-PIN-ROOT-1",root)
        }
        private fun step(parent: String,row: DirectoryEntry): String =
            fingerprint("FILERION-PIN-STEP-1",parent,row.documentId,row.displayName)

        private fun valid(pin: Pin): Boolean =
            MergeSourceExclusion.validFingerprint(pin.root) &&
                pin.steps.size in 1..MAX_DEPTH && pin.steps.all(MergeSourceExclusion::validFingerprint) &&
                pin.label.length in 1..MAX_LABEL && pin.label == DisplayLabel.safe(pin.label) &&
                pin.label.toByteArray(Charsets.UTF_8).toString(Charsets.UTF_8) == pin.label

        fun capture(root: String,trail: FolderTrail): Pin? {
            if (trail.depth !in 1..MAX_DEPTH) return null
            val key = rootKey(root)
            val steps = ArrayList<String>(trail.depth)
            var parent = key
            for (i in 0 until trail.depth) {
                parent = step(parent,requireNotNull(trail.frameAt(i)))
                steps.add(parent)
            }
            val raw = DisplayLabel.safe(requireNotNull(trail.currentName))
            val cut = minOf(raw.length,MAX_LABEL).let {
                if (it > 0 && raw[it-1].isHighSurrogate()) it-1 else it
            }
            val label = raw.take(cut).ifBlank { "?" }
            return Pin(key,java.util.Collections.unmodifiableList(steps),label).takeIf(::valid)
        }

        fun decode(value: String): PinnedFolders? {
            if (value.length !in 1..MAX_CHARS) return null
            val parts = value.split('|')
            if (parts.firstOrNull() != "1" || parts.size > MAX_PINS+1) return null
            var result = empty()
            for (part in parts.drop(1)) {
                val row = part.split(':')
                if (row.size != 3 || row[2].length !in 1..MAX_LABEL*4) return null
                val label = try { Base64.getUrlDecoder().decode(row[2]).toString(Charsets.UTF_8) }
                    catch (_: IllegalArgumentException) { return null }
                if (Base64.getUrlEncoder().withoutPadding().encodeToString(label.toByteArray(Charsets.UTF_8)) != row[2])
                    return null
                val pin = Pin(row[0],row[1].split(','),label)
                if (result.pins.any { it.root == pin.root && it.steps == pin.steps }) return null
                result = result.with(pin) ?: return null
            }
            return result
        }

        fun reobserve(root: String,pin: Pin,cancelled: () -> Boolean,timedOut: () -> Boolean,
                      list: (FolderTrail) -> DirectoryResult): Observation {
            fun check() {
                if (cancelled() || Thread.currentThread().isInterrupted)
                    throw InterruptedIOException("Saved folder cancelled")
                if (timedOut()) throw IOException("Saved folder time bound")
            }
            fun read(trail: FolderTrail): DirectoryResult.Entries {
                check()
                val result = list(trail)
                check()
                return when (result) {
                    is DirectoryResult.Entries -> result
                    is DirectoryResult.Failure -> when (result.reason) {
                        ListingFailure.DENIED -> throw SecurityException("Saved folder scope denied")
                        ListingFailure.CANCELLED -> throw InterruptedIOException("Saved folder cancelled")
                        else -> throw IOException("Saved folder unavailable")
                    }
                }
            }
            check()
            if (!valid(pin) || pin.root != rootKey(root)) throw IOException("Saved folder scope mismatch")
            var fresh = FolderTrail.root()
            var parent = pin.root
            for (wanted in pin.steps) {
                val observed = read(fresh)
                if (!observed.complete || observed.entries.size > DirectoryListing.MAX_ENTRIES)
                    throw IOException("Incomplete saved folder parent")
                var match: DirectoryEntry? = null
                val ids = HashSet<String>()
                for (row in observed.entries) {
                    check()
                    if (!ids.add(row.documentId)) throw IOException("Duplicate folder identity")
                    if (row.isDirectory && step(parent,row) == wanted) {
                        if (match != null) throw IOException("Ambiguous saved folder")
                        match = row
                    }
                }
                fresh = fresh.enter(match ?: throw IOException("Saved folder missing or renamed"),observed)
                    ?: throw IOException("Invalid saved folder ancestry")
                parent = wanted
            }
            return Observation(fresh,read(fresh))
        }
    }
}
