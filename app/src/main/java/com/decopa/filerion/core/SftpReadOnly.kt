package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.util.Collections
import java.util.UUID

internal enum class SftpNodeKind { DIRECTORY, FILE, LINK, OTHER }

internal data class SftpAttributes(val kind: SftpNodeKind, val bytes: Long?,
                                   val modifiedSeconds: Long?) {
    fun valid(): Boolean = (bytes == null || bytes >= 0) &&
        (modifiedSeconds == null || modifiedSeconds in 0..0xffff_ffffL)
}

/**
 * Trusted authenticated adapter contract. All paths are literal absolute
 * SFTP paths, never globs or shell expressions. Adapter must enforce the
 * supplied spec's host key BEFORE authentication, modern SSH algorithms,
 * bounded protocol messages, deadlines and cancellation. Enumeration must
 * stream entries synchronously and propagate visitor failures. No mutation API.
 */
internal interface SftpReadChannel : AutoCloseable {
    fun lstat(path: String): SftpAttributes
    fun realpath(path: String): String
    fun list(path: String, visit: (String,SftpAttributes) -> Unit)
    fun openRead(path: String): InputStream
}

internal fun interface SftpReadTransport {
    fun open(spec: SftpConnectionSpec, cancelled: () -> Boolean): SftpReadChannel
}

/**
 * Read-only client policy and private-stage bridge. No default transport.
 * Directory snapshots authorize only their exact rows in this client.
 * Prefix lstat and final realpath checks detect observed symlinks/aliases;
 * pre/post file attributes detect observed changes, not atomic remote identity.
 * SFTP v3 does not offer portable atomic no-follow traversal: a server-side
 * restricted read-only account/root is still necessary for containment.
 */
internal class SftpReadOnly(private val spec: SftpConnectionSpec,
                            private val transport: SftpReadTransport,
                            private val stager: PrivateCopyStager) {
    companion object {
        const val MAX_ENTRIES = 512
        const val MAX_BYTES = 32L * 1024 * 1024
        private fun reject(): Nothing = throw IOException("SFTP read rejected")
        private fun check(cancelled: () -> Boolean) {
            if (Thread.currentThread().isInterrupted || cancelled()) throw StagedCopy.Cancelled()
        }
        private fun <T> frozen(values: List<T>): List<T> =
            Collections.unmodifiableList(ArrayList(values))
    }

    internal class Entry internal constructor(val name: String, val attributes: SftpAttributes) {
        override fun toString(): String = "SftpReadOnly.Entry(redacted)"
    }
    internal class Listing internal constructor(private val owner: Any, val relative: List<String>,
                                                val entries: List<Entry>, val skipped: Int) {
        internal fun belongsTo(token: Any): Boolean = owner === token
        override fun toString(): String = "SftpReadOnly.Listing(redacted)"
    }

    private val owner = Any()

    private fun observe(channel: SftpReadChannel, relative: List<String>, directory: Boolean,
                        cancelled: () -> Boolean): SftpAttributes {
        val path = spec.resource(relative,directory) ?: reject()
        val parts = spec.root + relative
        check(cancelled)
        var attributes = channel.lstat("/")
        if (!attributes.valid() || attributes.kind != SftpNodeKind.DIRECTORY) reject()
        var prefix = ""
        for ((index,part) in parts.withIndex()) {
            check(cancelled)
            prefix += "/"+part
            attributes = channel.lstat(prefix)
            val expected = if (index == parts.lastIndex && !directory) SftpNodeKind.FILE
                else SftpNodeKind.DIRECTORY
            if (!attributes.valid() || attributes.kind != expected) reject()
        }
        check(cancelled)
        if (channel.realpath(path) != path) reject()
        check(cancelled)
        return attributes
    }

    private fun <T> withChannel(cancelled: () -> Boolean, body: (SftpReadChannel) -> T): T {
        try {
            check(cancelled)
            val result = transport.open(spec,cancelled).use { channel ->
                check(cancelled)
                body(channel)
            }
            check(cancelled)
            return result
        } catch (_: StagedCopy.Cancelled) {
            throw StagedCopy.Cancelled()
        } catch (_: Exception) {
            check(cancelled)
            reject() // transport exceptions can contain remote paths or credentials
        }
    }

    fun list(relative: List<String>, cancelled: () -> Boolean = { false }): Listing {
        check(cancelled)
        if (relative.size > 32-spec.root.size) reject()
        val folder = frozen(relative)
        val path = spec.resource(folder,true) ?: reject()
        return withChannel(cancelled) { channel ->
            observe(channel,folder,true,cancelled)
            val entries = ArrayList<Entry>()
            val names = HashSet<String>()
            var count = 0
            var skipped = 0
            channel.list(path) visit@{ name, attributes ->
                check(cancelled)
                if (++count > MAX_ENTRIES) reject()
                if (name == "." || name == "..") return@visit
                if (!attributes.valid()) reject()
                if (attributes.kind == SftpNodeKind.LINK || attributes.kind == SftpNodeKind.OTHER ||
                    spec.resource(folder+name,attributes.kind == SftpNodeKind.DIRECTORY) == null ||
                    (attributes.kind == SftpNodeKind.FILE &&
                        (attributes.bytes == null || attributes.modifiedSeconds == null))) {
                    skipped++
                } else {
                    if (!names.add(DestinationNamePolicy.key(name))) reject()
                    entries.add(Entry(name,attributes))
                }
            }
            observe(channel,folder,true,cancelled)
            Listing(owner,folder,frozen(entries),skipped)
        }
    }

    fun stage(listing: Listing, entry: Entry, id: UUID,
              cancelled: () -> Boolean = { false },
              progress: (TransferProgress) -> Unit = {}): PrivateStageReceipt {
        check(cancelled)
        if (!listing.belongsTo(owner) || listing.entries.none { it === entry } ||
            entry.attributes.kind != SftpNodeKind.FILE ||
            entry.attributes.modifiedSeconds == null) reject()
        val bytes = entry.attributes.bytes ?: reject()
        if (bytes !in 0..MAX_BYTES) reject()
        val relative = listing.relative+entry.name
        val path = spec.resource(relative,false) ?: reject()
        return stager.stageScopedObserved(id,MAX_BYTES,bytes,cancelled,progress) { consume ->
            withChannel(cancelled) { channel ->
                if (observe(channel,relative,false,cancelled) != entry.attributes) reject()
                consume({
                    check(cancelled)
                    channel.openRead(path)
                },cancelled)
                if (observe(channel,relative,false,cancelled) != entry.attributes) reject()
            }
            // The channel is closed before the stager may persist VERIFIED.
        }
    }
}
