package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

internal data class TarMember(val index: Int,val name: String,val directory: Boolean,val bytes: Long)

/** Restricted POSIX ustar, optionally inside a single verified GZIP member.
 * No filesystem paths are created. The full source is scanned and hashed on
 * each operation; selected bytes cannot become VERIFIED before final checks. */
internal object TarArchive {
    const val MAX_BYTES = 32L * 1024 * 1024
    const val MAX_ENTRIES = 512
    private const val BLOCK = 512
    private val plainTypes = setOf("application/x-tar","application/tar","application/octet-stream")
    private val gzipTypes = setOf("application/gzip","application/x-gzip","application/x-compressed-tar","application/octet-stream")
    fun compressed(name: String): Boolean = name.endsWith(".tar.gz",true) || name.endsWith(".tgz",true)
    fun eligible(entry: DirectoryEntry,listing: DirectoryResult.Entries): Boolean {
        val gzip = compressed(entry.displayName)
        val valid = if (gzip) entry.mimeType in gzipTypes
            else entry.displayName.endsWith(".tar",true) && entry.mimeType in plainTypes
        return valid && !entry.isDirectory && DirectoryListing.containsUniqueRow(entry,listing) &&
            (entry.sizeBytes == null || entry.sizeBytes in (if (gzip) 20L else 1024L)..
                (if (gzip) GzipExtraction.MAX_COMPRESSED else MAX_BYTES))
    }

    fun read(source: () -> InputStream,expected: Long?,gzip: Boolean,cancelled: () -> Boolean):
        ArchivePreviewObservation<List<TarMember>> = scan(source,expected,gzip,cancelled,null,null,null)

    fun extract(source: () -> InputStream,expected: Long?,gzip: Boolean,cancelled: () -> Boolean,
                approved: StagedCopyEvidence,selected: TarMember,
                consume: (() -> InputStream, () -> Boolean) -> Unit) {
        if (selected.directory || selected.bytes !in 0..MAX_BYTES) throw IOException("Unsupported TAR member")
        scan(source,expected,gzip,cancelled,approved,selected,consume)
    }

    fun textEligible(member: TarMember): Boolean =
        !member.directory && member.bytes in 0L..PlainTextPreview.MAX_BYTES.toLong() &&
            PlainTextPreview.archiveTextName(member.name.substringAfterLast('/'))

    /** Deliver only after the complete raw archive and selected member have
     * passed the same extraction scope and digest checks. */
    fun readMemberText(source: () -> InputStream,expected: Long?,gzip: Boolean,cancelled: () -> Boolean,
                       approved: StagedCopyEvidence,member: TarMember): TextPreview {
        if (!textEligible(member)) throw IOException("Unsupported TAR text member")
        var preview: TextPreview? = null
        extract(source,expected,gzip,cancelled,approved,member) { open,stopped ->
            preview = PlainTextPreview.readObserved(open,member.bytes,stopped)
        }
        if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        return preview ?: throw IOException("TAR text unavailable")
    }

    private class Node(val spelling: String,val directory: Boolean,var explicit: Boolean) {
        val children = HashMap<String,Node>()
    }
    private fun admit(path: String,directory: Boolean,root: Node) {
        val segments = path.split('/')
        if (segments.size > 32 || segments.any { DestinationNamePolicy.rejection(it) != null })
            throw IOException("Unsafe TAR path")
        var node = root
        for ((i,part) in segments.withIndex()) {
            val last = i == segments.lastIndex
            val folder = !last || directory
            val key = DestinationNamePolicy.key(part)
            val prior = node.children[key]
            if (prior == null) {
                val next = Node(part,folder,last)
                node.children[key] = next
                node = next
            } else {
                if (prior.spelling != part || !prior.directory || !folder || (last && prior.explicit))
                    throw IOException("Ambiguous TAR path")
                if (last) prior.explicit = true
                node = prior
            }
        }
    }

    private fun scan(source: () -> InputStream,expected: Long?,gzip: Boolean,cancelled: () -> Boolean,
                     approved: StagedCopyEvidence?,selected: TarMember?,
                     consume: (((() -> InputStream, () -> Boolean) -> Unit))?): ArchivePreviewObservation<List<TarMember>> {
        val limit = if (gzip) GzipExtraction.MAX_COMPRESSED else MAX_BYTES
        if (expected != null && expected !in (if (gzip) 20L else 1024L)..limit)
            throw IOException("TAR source size bound")
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        check()
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        val members = ArrayList<TarMember>()
        val root = Node("",true,true)
        var found = false
        var rootSeen = false
        val buffer = ByteArray(32*1024)
        val header = ByteArray(BLOCK)
        try {
            source().use { original ->
                val raw = object : InputStream() {
                    private val single = ByteArray(1)
                    override fun read(): Int = if (read(single,0,1) == -1) -1 else single[0].toInt() and 255
                    override fun read(b: ByteArray,off: Int,len: Int): Int {
                        check()
                        if (len == 0) return 0
                        val request = minOf(len.toLong(),(expected ?: limit)-count+1).toInt()
                        if (request <= 0) throw IOException("TAR source size bound")
                        val n = original.read(b,off,request)
                        check()
                        if (n == -1) return -1
                        if (n !in 1..request) throw IOException("Invalid TAR stream progress")
                        count += n
                        if (count > (expected ?: limit)) throw IOException("TAR source size bound")
                        digest.update(b,off,n)
                        return n
                    }
                    // The outer use owns the original stream.
                }
                val decoded = if (gzip) GzipExtraction.open(raw,expected,cancelled) else raw
                decoded.use { input ->
                    var total = 0L
                    fun readArchive(b: ByteArray,off: Int,len: Int): Int {
                        check()
                        val n = input.read(b,off,len)
                        check()
                        if (n != -1) {
                            if (n !in 1..len) throw IOException("Invalid TAR progress")
                            total += n
                            if (total > MAX_BYTES) throw IOException("TAR expanded bound")
                        }
                        return n
                    }
                    fun block(): Boolean {
                        var pos = 0
                        while (pos < BLOCK) {
                            val n = readArchive(header,pos,BLOCK-pos)
                            if (n == -1) {
                                if (pos == 0) return false
                                throw IOException("Truncated TAR block")
                            }
                            pos += n
                        }
                        return true
                    }
                    fun skipExact(bytes: Long,zero: Boolean) {
                        var remaining = bytes
                        while (remaining > 0) {
                            val n = readArchive(buffer,0,minOf(remaining,buffer.size.toLong()).toInt())
                            if (n < 0) throw IOException("Truncated TAR payload")
                            if (zero && (0 until n).any { buffer[it] != 0.toByte() })
                                throw IOException("Nonzero TAR padding")
                            remaining -= n
                        }
                    }
                    fun text(offset: Int,length: Int): String {
                        var end = offset
                        while (end < offset+length && header[end] != 0.toByte()) end++
                        if ((end until offset+length).any { header[it] != 0.toByte() })
                            throw IOException("Ambiguous TAR string")
                        return try {
                            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                                .onUnmappableCharacter(CodingErrorAction.REPORT)
                                .decode(ByteBuffer.wrap(header,offset,end-offset)).toString()
                        } catch (e: java.nio.charset.CharacterCodingException) { throw IOException("Invalid TAR name",e) }
                    }
                    fun octal(offset: Int,length: Int): Long {
                        var i = offset
                        val end = offset+length
                        while (i < end && header[i] == 32.toByte()) i++
                        var value = 0L
                        val start = i
                        while (i < end && header[i].toInt() in 48..55) {
                            val digit = header[i++].toInt()-48
                            if (value > (Long.MAX_VALUE-digit)/8) throw IOException("TAR number overflow")
                            value = value*8+digit
                        }
                        if (i == start || (i until end).any { header[it] != 0.toByte() && header[it] != 32.toByte() })
                            throw IOException("Unsupported TAR number")
                        return value
                    }
                    var zeros = 0
                    var index = 0
                    while (block()) {
                        if (header.all { it == 0.toByte() }) { zeros++; continue }
                        if (zeros != 0 || index >= MAX_ENTRIES) throw IOException("TAR terminator or member bound")
                        val checksum = header.indices.sumOf { if (it in 148..155) 32 else header[it].toInt() and 255 }
                        if (octal(148,8) != checksum.toLong() ||
                            !header.copyOfRange(257,265).contentEquals(byteArrayOf(117,115,116,97,114,0,48,48)))
                            throw IOException("Unsupported TAR header or checksum")
                        val size = octal(124,12)
                        if (size > MAX_BYTES || size > MAX_BYTES-total) throw IOException("TAR payload bound")
                        val directory = header[156] == 53.toByte()
                        if (!directory && header[156] != 0.toByte() && header[156] != 48.toByte())
                            throw IOException("Unsupported TAR member type")
                        if (directory && size != 0L || (157..256).any { header[it] != 0.toByte() })
                            throw IOException("Unsupported TAR link or directory")
                        val prefix = text(345,155)
                        val name = text(0,100)
                        val full = (if (prefix.isEmpty()) name else "$prefix/$name").removePrefix("./")
                        val path = if (directory) full.removeSuffix("/") else full
                        val memberIndex = index++
                        if (directory && (path.isEmpty() || path == ".") && (name == "./" || name == ".")) {
                            if (rootSeen || prefix.isNotEmpty()) throw IOException("Duplicate TAR root")
                            rootSeen = true
                            continue
                        }
                        admit(path,directory,root)
                        val member = TarMember(memberIndex,path,directory,size)
                        members.add(member)
                        if (selected?.index == memberIndex) {
                            if (selected != member || found || consume == null) throw IOException("TAR member changed")
                            var left = size
                            var opened = false
                            var active = true
                            var closed = false
                            var eof = false
                            val slice = object : InputStream() {
                                private val single = ByteArray(1)
                                // Explicit receiver: never dispatch to an enclosing archive reader.
                                override fun read(): Int = if (this.read(single,0,1) == -1) -1 else single[0].toInt() and 255
                                override fun read(b: ByteArray,off: Int,len: Int): Int {
                                    if (off < 0 || len < 0 || off > b.size-len)
                                        throw IndexOutOfBoundsException()
                                    check()
                                    if (!active || closed) throw IOException("TAR member stream closed")
                                    if (len == 0) return 0
                                    if (left == 0L) { eof = true; return -1 }
                                    val n = readPayload(b,off,minOf(len.toLong(),left).toInt())
                                    left -= n
                                    return n
                                }
                                override fun close() { closed = true }
                                private fun readPayload(b: ByteArray,off: Int,len: Int): Int {
                                    val n = input.read(b,off,len)
                                    check()
                                    if (n !in 1..len) throw IOException("Truncated TAR member")
                                    total += n
                                    if (total > MAX_BYTES) throw IOException("TAR expanded bound")
                                    return n
                                }
                            }
                            try {
                                consume({
                                    check()
                                    if (!active || opened) throw IOException("TAR member stream unavailable")
                                    opened = true
                                    slice
                                },cancelled)
                            } finally {
                                active = false
                                closed = true
                            }
                            if (!opened || !eof || left != 0L) throw IOException("Incomplete TAR member")
                            found = true
                        } else skipExact(size,false)
                        skipExact((BLOCK-size%BLOCK)%BLOCK,true)
                    }
                    if (zeros < 2) throw IOException("Missing TAR terminator")
                }
                if (expected != null && count != expected) throw IOException("TAR source length changed")
            }
            check()
            val hex = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            val evidence = StagedCopyEvidence(count,hex)
            if (selected != null && (!found || approved != evidence)) throw IOException("TAR source changed")
            return ArchivePreviewObservation(members.toList(),evidence)
        } finally { buffer.fill(0); header.fill(0) }
    }
}
