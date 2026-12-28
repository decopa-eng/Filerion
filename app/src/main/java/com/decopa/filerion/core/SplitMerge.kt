package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** Bounded, versioned integrity contract for caller-owned private stages.
 * Factories must create new private objects; no paths or publication authority.
 * Failed/partial outputs are never verified and must not be published. The
 * caller owns journal, quota, scope, recovery and any eventual publication. */
internal object SplitMerge {
    const val MAX_BYTES = 32L * 1024 * 1024
    const val MAX_PARTS = 64
    const val MAX_MANIFEST_CHARS = 8192
    private const val BUFFER_BYTES = 64 * 1024
    private const val HEADER = "FILERION-PARTS-1"

    data class Part(val index: Int, val bytes: Long, val sha256: String)
    class Manifest internal constructor(val bytes: Long, val partBytes: Long,
                                         val sha256: String, parts: List<Part>) {
        private val retained = parts.toList()
        val parts: List<Part> get() = retained.toList()
    }

    private fun digest() = MessageDigest.getInstance("SHA-256")
    private fun hex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) {
            val v = b.toInt() and 255
            append("0123456789abcdef"[v ushr 4])
            append("0123456789abcdef"[v and 15])
        }
    }
    private fun hashValid(s: String) = s.length == 64 && s.all { it in '0'..'9' || it in 'a'..'f' }
    private fun count(bytes: Long, partBytes: Long): Int {
        if (bytes !in 0L..MAX_BYTES || partBytes !in 1L..MAX_BYTES) throw IOException("Part budget")
        val n = if (bytes == 0L) 1L else 1L + (bytes - 1L) / partBytes
        if (n > MAX_PARTS) throw IOException("Too many parts")
        return n.toInt()
    }
    private fun length(bytes: Long, partBytes: Long, index: Int) =
        minOf(partBytes, bytes - index.toLong() * partBytes)
    private fun validate(manifest: Manifest): List<Part> {
        val parts = manifest.parts
        if (!hashValid(manifest.sha256) || parts.size != count(manifest.bytes,manifest.partBytes))
            throw IOException("Invalid manifest")
        for ((i, part) in parts.withIndex()) {
            if (part.index != i || part.bytes != length(manifest.bytes,manifest.partBytes,i) || !hashValid(part.sha256))
                throw IOException("Invalid part entry")
        }
        return parts
    }

    /** Canonical ASCII grammar, no filenames, provider IDs, credentials or paths. */
    fun encode(manifest: Manifest): String {
        val parts = validate(manifest)
        return buildString {
            append(HEADER).append('\n')
            append(manifest.bytes).append(' ').append(manifest.partBytes).append(' ')
                .append(manifest.sha256).append('\n')
            for (part in parts) append(part.index).append(' ').append(part.bytes).append(' ')
                .append(part.sha256).append('\n')
        }
    }

    fun decode(text: String): Manifest {
        if (text.length !in 1..MAX_MANIFEST_CHARS || !text.endsWith('\n')) throw IOException("Manifest bounds")
        val lines = text.dropLast(1).split('\n')
        if (lines.size !in 3..MAX_PARTS+2 || lines[0] != HEADER) throw IOException("Manifest version")
        fun fields(line: String): List<String> = line.split(' ').also {
            if (it.size != 3 || it.any(String::isEmpty)) throw IOException("Manifest syntax")
        }
        fun number(s: String): Long {
            if (s.length !in 1..8 || s.any { it !in '0'..'9' } || (s.length > 1 && s[0] == '0'))
                throw IOException("Manifest number")
            return s.toLong()
        }
        val header = fields(lines[1])
        val bytes = number(header[0]); val partBytes = number(header[1])
        if (lines.size - 2 != count(bytes,partBytes)) throw IOException("Missing parts")
        val parts = lines.drop(2).map { line ->
            val row = fields(line)
            val index = number(row[0])
            if (index >= MAX_PARTS) throw IOException("Part index")
            Part(index.toInt(),number(row[1]),row[2])
        }
        return Manifest(bytes,partBytes,header[2],parts).also { validate(it) }
    }

    private fun check(cancelled: () -> Boolean) {
        if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
    }
    private fun eof(input: InputStream, cancelled: () -> Boolean) {
        check(cancelled)
        val extra = input.read()
        check(cancelled)
        if (extra != -1) throw IOException("Excess bytes")
    }
    private fun transfer(input: InputStream, output: OutputStream?, bytes: Long,
                         buffer: ByteArray, cancelled: () -> Boolean,
                         whole: MessageDigest? = null): String {
        val part = digest()
        var remaining = bytes
        while (remaining > 0) {
            check(cancelled)
            val request = minOf(remaining,buffer.size.toLong()).toInt()
            val n = input.read(buffer,0,request)
            check(cancelled)
            if (n !in 1..request) throw IOException("Short or invalid stream")
            part.update(buffer,0,n)
            whole?.update(buffer,0,n)
            output?.write(buffer,0,n)
            remaining -= n
        }
        check(cancelled)
        return hex(part.digest())
    }
    private fun verify(open: () -> InputStream, bytes: Long, expected: String,
                       buffer: ByteArray, cancelled: () -> Boolean) {
        check(cancelled)
        val actual = open().use { input ->
            val hash = transfer(input,null,bytes,buffer,cancelled)
            eof(input,cancelled)
            hash
        }
        check(cancelled)
        if (actual != expected) throw IOException("Stage readback mismatch")
    }

    /** Read-only manifest of one bounded exact byte observation. No parts
     * created, no stage verification or authority to publish or merge. */
    fun inspect(bytes: Long, partBytes: Long, openSource: () -> InputStream,
                cancelled: () -> Boolean = { false }): Manifest {
        val n = count(bytes,partBytes)
        val buffer = ByteArray(BUFFER_BYTES)
        val whole = digest()
        try {
            check(cancelled)
            val parts = openSource().use { input ->
                val result = ArrayList<Part>(n)
                for (i in 0 until n) {
                    val size = length(bytes,partBytes,i)
                    result.add(Part(i,size,transfer(input,null,size,buffer,cancelled,whole)))
                }
                eof(input,cancelled)
                result
            }
            check(cancelled)
            return Manifest(bytes,partBytes,hex(whole.digest()),parts)
        } finally { buffer.fill(0) }
    }

    /** Capture one part while verifying every source part and the whole digest.
     * Caller owns and clears destination after any subsequent scope/stage check. */
    fun capturePart(manifest: Manifest, index: Int, destination: ByteArray,
                    openSource: () -> InputStream, cancelled: () -> Boolean = { false }) {
        var complete = false
        try {
            val parts = validate(manifest)
            val selected = parts.getOrNull(index) ?: throw IOException("Invalid selected part")
            if (selected.bytes > 1024L * 1024 || destination.size.toLong() != selected.bytes)
                throw IOException("Selected part buffer bound")
            val buffer = ByteArray(BUFFER_BYTES)
            try {
                check(cancelled)
                val whole = digest()
                var offset = 0
                val sink = object : OutputStream() {
                    override fun write(b: Int) {
                        if (offset >= destination.size) throw IOException("Part overflow")
                        destination[offset++] = b.toByte()
                    }
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        if (len < 0 || len > destination.size-offset) throw IOException("Part overflow")
                        b.copyInto(destination,offset,off,off+len)
                        offset += len
                    }
                }
                openSource().use { input ->
                    for (part in parts) {
                        val hash = transfer(input,if (part.index == index) sink else null,
                            part.bytes,buffer,cancelled,whole)
                        if (hash != part.sha256) throw IOException("Source part changed")
                    }
                    eof(input,cancelled)
                }
                check(cancelled)
                if (offset != destination.size || hex(whole.digest()) != manifest.sha256)
                    throw IOException("Source manifest changed")
                complete = true
            } finally { buffer.fill(0) }
        } finally { if (!complete) destination.fill(0) }
    }

    /** Split one known-length observation, verify each closed private stage.
     * No manifest is returned until all parts, source EOF and closure succeed. */
    fun split(bytes: Long, partBytes: Long, openSource: () -> InputStream,
              createPart: (Int) -> OutputStream, reopenPart: (Int) -> InputStream,
              cancelled: () -> Boolean = { false }): Manifest {
        val n = count(bytes,partBytes)
        val buffer = ByteArray(BUFFER_BYTES)
        val whole = digest()
        try {
            check(cancelled)
            val parts = openSource().use { input ->
                val result = ArrayList<Part>(n)
                for (i in 0 until n) {
                    check(cancelled)
                    val size = length(bytes,partBytes,i)
                    val hash = createPart(i).use { output -> transfer(input,output,size,buffer,cancelled,whole) }
                    verify({ reopenPart(i) },size,hash,buffer,cancelled)
                    result.add(Part(i,size,hash))
                }
                eof(input,cancelled)
                result
            }
            check(cancelled)
            return Manifest(bytes,partBytes,hex(whole.digest()),parts)
        } finally { buffer.fill(0) }
    }

    /** Verify the ordered observations without creating an output. Each trusted
     * synchronous scope adapter must finish its pre/post checks and call the
     * consumer exactly once. No stable-version or provenance claim. */
    fun verifyParts(manifest: Manifest,
                    withPart: (Int, (() -> InputStream, () -> Boolean) -> Unit) -> Unit,
                    cancelled: () -> Boolean = { false }): Boolean =
        observeParts(manifest,withPart,null,cancelled)

    /** Borrow an app-private output; the journal owner must close and reread it
     * before marking VERIFIED. Never use this to write to a provider target. */
    fun writeVerifiedParts(manifest: Manifest,
                           withPart: (Int, (() -> InputStream, () -> Boolean) -> Unit) -> Unit,
                           output: OutputStream, cancelled: () -> Boolean = { false }) {
        if (!observeParts(manifest,withPart,output,cancelled))
            throw IOException("Merged part or whole digest mismatch")
    }

    private fun observeParts(manifest: Manifest,
                             withPart: (Int, (() -> InputStream, () -> Boolean) -> Unit) -> Unit,
                             output: OutputStream?, cancelled: () -> Boolean): Boolean {
        val parts = validate(manifest)
        val buffer = ByteArray(BUFFER_BYTES)
        val whole = digest()
        val owner = Thread.currentThread()
        try {
            for (part in parts) {
                check(cancelled)
                var invoked = false
                var repeated = false
                var complete = false
                var matches = false
                var accepting = true
                try {
                    withPart(part.index) { open, stopped ->
                        if (Thread.currentThread() !== owner || !accepting)
                            throw IOException("Part adapter must be synchronous")
                        if (invoked) {
                            repeated = true
                            throw IOException("Repeated part adapter")
                        }
                        invoked = true
                        val stop = { cancelled() || stopped() }
                        check(stop)
                        val hash = open().use { input ->
                            val actual = transfer(input,output,part.bytes,buffer,stop,whole)
                            eof(input,stop)
                            actual
                        }
                        check(stop)
                        matches = hash == part.sha256
                        complete = true
                    }
                } finally { accepting = false }
                check(cancelled)
                if (!complete || repeated) throw IOException("Incomplete part observation")
                if (!matches) return false
            }
            check(cancelled)
            return hex(whole.digest()) == manifest.sha256
        } finally { buffer.fill(0) }
    }

    /** Merge only explicitly supplied ordered part streams into a new private
     * stage. Validate each digest and exact length, whole digest and readback.
     * A failure can leave a private prefix; never treat it as verified. */
    fun merge(manifest: Manifest, openPart: (Int) -> InputStream,
              createStage: () -> OutputStream, reopenStage: () -> InputStream,
              cancelled: () -> Boolean = { false }) {
        val parts = validate(manifest)
        val buffer = ByteArray(BUFFER_BYTES)
        val whole = digest()
        try {
            check(cancelled)
            createStage().use { output ->
                for (part in parts) {
                    check(cancelled)
                    val hash = openPart(part.index).use { input ->
                        val actual = transfer(input,output,part.bytes,buffer,cancelled,whole)
                        eof(input,cancelled)
                        actual
                    }
                    check(cancelled)
                    if (hash != part.sha256) throw IOException("Part digest mismatch")
                }
            }
            check(cancelled)
            if (hex(whole.digest()) != manifest.sha256) throw IOException("Whole digest mismatch")
            verify(reopenStage,manifest.bytes,manifest.sha256,buffer,cancelled)
        } finally { buffer.fill(0) }
    }
}
