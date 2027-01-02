package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.zip.CheckedInputStream
import java.util.zip.CRC32
import java.util.zip.ZipFile

/** Complete original archive bytes, already verified against the private
 * stage. Does not attest member payloads, authenticity or a stable provider. */
internal data class ArchivePreviewObservation<T>(val value: T, val evidence: StagedCopyEvidence)

/** Literal filtering of the same bounded labels actually shown to the user.
 * Never search unshown tails, sizes, raw bytes or provider identities. */
internal object ZipMemberView {
    private const val MAX_LABEL = 240
    // POSIX ustar name (100 bytes), prefix (155 bytes) and separator.
    private const val MAX_TAR_LABEL = 256

    fun label(member: ZipMember): String = boundedLabel(member.name,MAX_LABEL)
    fun tarLabel(member: TarMember): String = boundedLabel(member.name,MAX_TAR_LABEL)

    private fun boundedLabel(name: String,maxChars: Int): String {
        val raw = DisplayLabel.safe(name)
        if (raw.length <= maxChars) return raw
        val cut = if (raw[maxChars-1].isHighSurrogate()) maxChars-1 else maxChars
        return raw.take(cut) + "…"
    }

    fun matchingIndices(labels: List<String>, query: String): List<Int>? {
        if (labels.size > minOf(ZipMetadataIndex.MAX_ENTRIES,TarArchive.MAX_ENTRIES) ||
            labels.any { it.length > MAX_TAR_LABEL+1 } ||
            query.length > EntryView.MAX_QUERY_CHARS) return null
        var i = 0
        while (i < query.length) {
            val c = query[i++]
            if (c.isISOControl()) return null
            if (c.isHighSurrogate()) {
                if (i >= query.length || !query[i].isLowSurrogate()) return null
                i++
            } else if (c.isLowSurrogate()) return null
        }
        return labels.indices.filter { labels[it].contains(query,ignoreCase=true) }
    }
}

internal object ZipPreviewPolicy {
    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        DirectoryListing.containsUniqueRow(entry,listing) && !entry.isDirectory &&
            (entry.mimeType == "application/zip" || entry.mimeType == "application/x-zip-compressed") &&
            (entry.sizeBytes == null || entry.sizeBytes in 22L..ZipMetadataIndex.MAX_ARCHIVE)
}

/** Filename hint only. Preview strictly decoded literal text, never execute
 * or interpret HTML, markup, configuration or scripts. Read the entire member
 * within the byte cap even when the displayed character count is clipped. */
internal object ZipMemberTextPolicy {
    fun eligible(member: ZipMember): Boolean =
        ZipExtractionPolicy.eligible(member) &&
            member.bytes in 0L..PlainTextPreview.MAX_BYTES.toLong() &&
            PlainTextPreview.archiveTextName(ZipExtractionPolicy.name(member))
}

/** Dedicated disposable single-owner workspace, not a copy/recovery workspace.
 * Only the reserved slot is owned by this service. Its contents never represent
 * a committed user operation. An orphan from process death is disposable.
 * No arbitrary caller path, external file effect or journal. Selected member
 * extraction streams only to the trusted scoped staging transaction.
 */
internal class ZipPreviewWorkspace(private val directory: Path) {
    private val slot = directory.resolve("preview.zip")
    private var busy = false
    init {
        Files.createDirectories(directory)
        require(Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
    }
    private fun check(cancelled: () -> Boolean) {
        if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
    }
    private fun clearSlot() {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) throw IOException("Invalid ZIP workspace")
        if (Files.notExists(slot, LinkOption.NOFOLLOW_LINKS)) return
        if (!Files.isRegularFile(slot, LinkOption.NOFOLLOW_LINKS)) throw IOException("Invalid ZIP preview slot")
        Files.delete(slot)
    }

    fun read(openSource: () -> InputStream, expectedBytes: Long?,
             cancelled: () -> Boolean = { false }): List<ZipMember> =
        readObservation(openSource,expectedBytes,cancelled).value

    fun readObservation(openSource: () -> InputStream, expectedBytes: Long?,
                        cancelled: () -> Boolean = { false }): ArchivePreviewObservation<List<ZipMember>> =
        withArchive(openSource,expectedBytes,cancelled) { _,members,evidence ->
            ArchivePreviewObservation(members,evidence)
        }

    fun readEpubText(openSource: () -> InputStream, expectedBytes: Long?, chapter: Int,
                     approved: StagedCopyEvidence?, cancelled: () -> Boolean):
                     ArchivePreviewObservation<EpubTextPreview.Chapter> =
        withArchive(openSource,expectedBytes,cancelled) { path,members,evidence ->
            if (approved != null && approved != evidence) throw IOException("EPUB observation changed")
            ZipFile(path.toFile(),Charsets.UTF_8).use { zip ->
                val result = EpubTextPreview.read(members,chapter,cancelled) { name,limit ->
                    val member = members.singleOrNull { it.name == name }
                        ?: throw IOException("Missing EPUB member")
                    if (!ZipExtractionPolicy.eligible(member) || member.bytes !in 1L..limit.toLong())
                        throw IOException("EPUB member outside bound")
                    val entry = zip.getEntry(name) ?: throw IOException("Missing EPUB entry")
                    if (ZipMember(entry.name,entry.isDirectory,entry.size,entry.compressedSize,
                            entry.crc,entry.method) != member) throw IOException("EPUB member changed")
                    val bytes = ByteArray(member.bytes.toInt())
                    try {
                        val crc = CRC32()
                        CheckedInputStream(zip.getInputStream(entry),crc).use { input ->
                            var count = 0
                            while (count < bytes.size) {
                                check(cancelled)
                                val n = input.read(bytes,count,bytes.size-count)
                                if (n <= 0 || n > bytes.size-count) throw IOException("Invalid EPUB member length")
                                count += n
                            }
                            check(cancelled)
                            if (input.read() != -1 || crc.value != member.crc32)
                                throw IOException("EPUB member integrity mismatch")
                        }
                        bytes
                    } catch (t: Throwable) { bytes.fill(0); throw t }
                }
                ArchivePreviewObservation(result,evidence)
            }
        }

    fun readOfficeText(openSource: () -> InputStream,expectedBytes: Long?,kind: OfficePackagePreview.Kind,
                       index: Int,approved: StagedCopyEvidence?,cancelled: () -> Boolean):
                       ArchivePreviewObservation<OfficePartTextPreview.Part> =
        withArchive(openSource,expectedBytes,cancelled) { path,members,evidence ->
            if (approved != null && approved != evidence) throw IOException("Office observation changed")
            ZipFile(path.toFile(),Charsets.UTF_8).use { zip ->
                val result = OfficePartTextPreview.read(kind,members,index,cancelled) { name ->
                    val member = members.singleOrNull { it.name == name }
                        ?: throw IOException("Missing Office text part")
                    if (!ZipExtractionPolicy.eligible(member) ||
                        member.bytes !in 1L..OfficePartTextPreview.MAX_XML_BYTES.toLong())
                        throw IOException("Office XML part outside bound")
                    val entry = zip.getEntry(name) ?: throw IOException("Missing Office entry")
                    if (ZipMember(entry.name,entry.isDirectory,entry.size,entry.compressedSize,
                            entry.crc,entry.method) != member) throw IOException("Office entry changed")
                    val bytes = ByteArray(member.bytes.toInt())
                    try {
                        val crc = CRC32()
                        CheckedInputStream(zip.getInputStream(entry),crc).use { input ->
                            var count = 0
                            while (count < bytes.size) {
                                check(cancelled)
                                val n = input.read(bytes,count,bytes.size-count)
                                if (n !in 1..bytes.size-count) throw IOException("Invalid Office part length")
                                count += n
                            }
                            check(cancelled)
                            if (input.read() != -1 || crc.value != member.crc32)
                                throw IOException("Office member integrity mismatch")
                        }
                        bytes
                    } catch (t: Throwable) { bytes.fill(0); throw t }
                }
                ArchivePreviewObservation(result,evidence)
            }
        }

    /** Read only the conventional main document part, from one verified private archive. */
    fun readDocxText(openSource: () -> InputStream, expectedBytes: Long?,
                     cancelled: () -> Boolean): TextPreview =
        withArchive(openSource,expectedBytes,cancelled) { path,members,_ ->
            OfficePackagePreview.inspect(OfficePackagePreview.Kind.DOCX,members,cancelled)
            val member = members.single { it.name == OfficePackagePreview.Kind.DOCX.mainPart }
            if (!ZipExtractionPolicy.eligible(member) || member.bytes !in 1L..DocxTextPreview.MAX_XML_BYTES.toLong())
                throw IOException("DOCX main part outside preview bound")
            ZipFile(path.toFile(),Charsets.UTF_8).use { zip ->
                val entry = zip.getEntry(member.name) ?: throw IOException("Missing document part")
                if (ZipMember(entry.name,entry.isDirectory,entry.size,entry.compressedSize,
                        entry.crc,entry.method) != member) throw IOException("Document part changed")
                val bytes = ByteArray(member.bytes.toInt())
                try {
                    val crc = CRC32()
                    CheckedInputStream(zip.getInputStream(entry),crc).use { input ->
                        var count = 0
                        while (count < bytes.size) {
                            check(cancelled)
                            val n = input.read(bytes,count,bytes.size-count)
                            if (n <= 0 || n > bytes.size-count) throw IOException("Invalid document part length")
                            count += n
                        }
                        check(cancelled)
                        if (input.read() != -1 || crc.value != member.crc32)
                            throw IOException("Document part integrity mismatch")
                    }
                    DocxTextPreview.parse(bytes,cancelled)
                } finally { bytes.fill(0) }
            }
        }

    /** Reuse the existing exact archive/selected member and CRC checks.
     * PlainTextPreview.readObserved consumes exact declared length plus EOF
     * within the byte bound; no result is delivered before extract returns. */
    fun readMemberText(openSource: () -> InputStream,expectedBytes: Long?,
                       approved: StagedCopyEvidence,member: ZipMember,cancelled: () -> Boolean): TextPreview {
        if (!ZipMemberTextPolicy.eligible(member)) throw IOException("Unsupported ZIP text member")
        var preview: TextPreview? = null
        extract(openSource,expectedBytes,approved,member,cancelled) { open,stopped ->
            preview = PlainTextPreview.readObserved(open,member.bytes,stopped)
        }
        check(cancelled)
        return preview ?: throw IOException("ZIP text unavailable")
    }

    /** Copy only one explicitly selected member from the exact reviewed archive.
     * The caller's scoped staging transaction must not commit until this returns. */
    fun extract(openSource: () -> InputStream, expectedBytes: Long?,
                approved: StagedCopyEvidence, member: ZipMember, cancelled: () -> Boolean,
                consume: (() -> InputStream, () -> Boolean) -> Unit) {
        if (!ZipExtractionPolicy.eligible(member)) throw IOException("Unsupported ZIP member")
        withArchive(openSource,expectedBytes,cancelled) { path,members,evidence ->
            if (evidence != approved || members.singleOrNull { it.name == member.name } != member)
                throw IOException("ZIP observation changed")
            ZipFile(path.toFile(),Charsets.UTF_8).use { zip ->
                val entry = zip.getEntry(member.name) ?: throw IOException("Missing ZIP member")
                if (ZipMember(entry.name,entry.isDirectory,entry.size,entry.compressedSize,
                        entry.crc,entry.method) != member) throw IOException("ZIP member changed")
                val crc = CRC32()
                var opened = false
                var count = 0L
                var eof = false
                // Own the actual ZIP stream even if the consumer aborts or
                // neglects to close its borrowed view. CRC alone cannot prove EOF.
                CheckedInputStream(zip.getInputStream(entry),crc).use { input ->
                    var closed = false
                    fun account(n: Int) {
                        check(cancelled)
                        if (n == -1) {
                            if (count != member.bytes) throw IOException("ZIP member ended early")
                            eof = true
                        } else {
                            if (n <= 0 || n.toLong() > member.bytes-count)
                                throw IOException("ZIP member length or progress mismatch")
                            count += n
                        }
                    }
                    val stream = object : InputStream() {
                        private fun ready() {
                            check(cancelled)
                            if (closed) throw IOException("ZIP member stream closed")
                        }
                        override fun read(): Int {
                            ready()
                            val value = input.read()
                            if (value !in -1..255) throw IOException("Invalid ZIP member byte")
                            account(if (value == -1) -1 else 1)
                            return value
                        }
                        override fun read(buffer: ByteArray,offset: Int,length: Int): Int {
                            if (offset < 0 || length < 0 || offset > buffer.size-length)
                                throw IndexOutOfBoundsException()
                            ready()
                            if (length == 0) return 0
                            val request = minOf(length.toLong(),member.bytes-count+1).toInt()
                            val n = input.read(buffer,offset,request)
                            if (n > request) throw IOException("Invalid ZIP member read count")
                            account(n)
                            return n
                        }
                        override fun close() { closed = true }
                    }
                    consume({
                        check(cancelled)
                        if (opened) throw IOException("Member stream already opened")
                        opened = true
                        stream
                    },cancelled)
                    closed = true
                    if (!opened || !eof || count != member.bytes || crc.value != member.crc32)
                        throw IOException("ZIP member incomplete or CRC mismatch")
                    check(cancelled)
                }
                check(cancelled)
            }
        }
    }

    @Synchronized
    fun clearDisposable(cancelled: () -> Boolean = { false }): Boolean {
        if (busy) throw IOException("ZIP preview active")
        return PreviewSlotCleanup.clear(directory,PreviewSlotCleanup.Slot.ZIP,cancelled)
    }

    @Synchronized
    private fun <T> withArchive(openSource: () -> InputStream, expectedBytes: Long?,
                         cancelled: () -> Boolean,
                         action: (Path,List<ZipMember>,StagedCopyEvidence) -> T): T {
        if (busy) throw IOException("ZIP preview already active")
        if (expectedBytes != null && expectedBytes !in 22L..ZipMetadataIndex.MAX_ARCHIVE)
            throw IOException("ZIP preview size bound")
        busy = true
        try {
            check(cancelled)
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) throw IOException("Invalid ZIP workspace")
            Files.newDirectoryStream(directory).use { paths ->
                for (path in paths) {
                    if (path != slot) throw IOException("Unrecognized ZIP workspace entry")
                }
            }
            clearSlot()
            check(cancelled)
            var created = false
            var failure: Throwable? = null
            try {
                val evidence = StagedCopy.verify(openSource, {
                    Files.newOutputStream(slot, StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).also { created = true }
                }, { Files.newInputStream(slot, LinkOption.NOFOLLOW_LINKS) },
                    ZipMetadataIndex.MAX_ARCHIVE, expectedBytes, cancelled)
                val members = ZipMetadataIndex.readPrivate(slot, cancelled)
                val result = action(slot,members,evidence)
                StagedCopy.revalidate({ Files.newInputStream(slot, LinkOption.NOFOLLOW_LINKS) }, evidence, cancelled)
                check(cancelled)
                return result
            } catch (t: Throwable) {
                failure = t
                throw t
            } finally {
                if (created) {
                    try { clearSlot() }
                    catch (cleanup: Exception) {
                        val original = failure
                        if (original != null) original.addSuppressed(cleanup) else throw cleanup
                    }
                }
            }
        } finally { busy = false }
    }
}
