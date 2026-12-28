package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.security.MessageDigest

data class StagedCopyEvidence(val bytes: Long, val sha256: String) {
    init {
        require(bytes >= 0)
        require(sha256.length == 64 && sha256.all { it in '0'..'9' || it in 'a'..'f' })
    }
}

/**
 * Copies only into a caller-owned private staging object and verifies its reopened contents.
 * Factories must refer to that same staging object; this component grants no file authority.
 * Owns and closes opened streams. On any failure the caller must retain/clean up only its
 * positively identified staging object. No publication, durability, source-version or
 * provider-identity guarantee; never use this evidence alone to authorize deletion.
 */
object StagedCopy {
    class Cancelled : InterruptedIOException("Staging cancelled")
    private const val BUFFER_SIZE = 64 * 1024

    private fun checkCancellation(cancelled: () -> Boolean) {
        if (cancelled() || Thread.currentThread().isInterrupted) throw Cancelled()
    }

    private fun scan(input: InputStream, limit: Long, buffer: ByteArray,
                     cancelled: () -> Boolean, output: OutputStream? = null,
                     progress: (Long) -> Unit = {}): Pair<Long, ByteArray> {
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        while (true) {
            checkCancellation(cancelled)
            val remaining = limit - count
            val request = if (remaining >= buffer.size) buffer.size else remaining.toInt() + 1
            val n = input.read(buffer, 0, request)
            checkCancellation(cancelled)
            if (n == -1) break
            if (n <= 0 || n > request) throw IOException("Invalid stream progress")
            if (n.toLong() > remaining) throw IOException("Size exceeds staging bound")
            output?.write(buffer, 0, n)
            digest.update(buffer, 0, n)
            count += n
            progress(count)
        }
        return count to digest.digest()
    }

    private fun hex(bytes: ByteArray): String {
        val alphabet = "0123456789abcdef"
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xff
            chars[i * 2] = alphabet[value ushr 4]
            chars[i * 2 + 1] = alphabet[value and 15]
        }
        return chars.concatToString()
    }

    /** One bounded stream observation, not a stable version or verified
     * private stage. Caller owns and clears the reusable buffer. */
    internal fun hashBounded(open: () -> InputStream, maxBytes: Long, buffer: ByteArray,
                             cancelled: () -> Boolean): StagedCopyEvidence {
        require(maxBytes >= 0 && buffer.size in 1..BUFFER_SIZE)
        checkCancellation(cancelled)
        val (count, hash) = open().use { scan(it,maxBytes,buffer,cancelled) }
        checkCancellation(cancelled)
        return StagedCopyEvidence(count,hex(hash))
    }

    /** Bounded read-only hash of one exact-length stream, not stable object identity. */
    internal fun hashExact(open: () -> InputStream, expectedBytes: Long, buffer: ByteArray,
                           cancelled: () -> Boolean): StagedCopyEvidence {
        require(expectedBytes >= 0 && buffer.size in 1..BUFFER_SIZE)
        checkCancellation(cancelled)
        val (count, hash) = open().use { scan(it, expectedBytes, buffer, cancelled) }
        checkCancellation(cancelled)
        if (count != expectedBytes) throw IOException("Source size changed")
        return StagedCopyEvidence(count, hex(hash))
    }

    /**
     * Stream one exact, previously revalidated private object to a trusted sink.
     * No ownership of the sink: caller owns transport closure and peer acknowledgement.
     * A failed or cancelled transfer may have sent a prefix; never report it as complete.
     */
    internal fun streamExact(open: () -> InputStream, output: OutputStream,
                             evidence: StagedCopyEvidence, cancelled: () -> Boolean) =
        streamExactObserved(open,output,evidence,cancelled) {}

    /** Reports only body bytes actually written to the borrowed sink.
     * A full count is not a digest match or a peer acknowledgement. */
    internal fun streamExactObserved(open: () -> InputStream, output: OutputStream,
                            evidence: StagedCopyEvidence, cancelled: () -> Boolean,
                            progress: (TransferProgress) -> Unit) {
        val buffer = ByteArray(BUFFER_SIZE)
        try {
            checkCancellation(cancelled)
            val (count, digest) = open().use { input ->
                progress(TransferProgress(TransferPass.COPY,0,evidence.bytes))
                scan(input, evidence.bytes, buffer, cancelled, output) {
                    progress(TransferProgress(TransferPass.COPY,it,evidence.bytes))
                }
            }
            checkCancellation(cancelled)
            if (count != evidence.bytes || hex(digest) != evidence.sha256)
                throw IOException("Stream evidence mismatch")
            output.flush()
            checkCancellation(cancelled)
        } finally { buffer.fill(0) }
    }

    /** Read-only comparison to historical evidence; never grants publication authority. */
    fun revalidate(openStage: () -> InputStream, evidence: StagedCopyEvidence,
                   cancelled: () -> Boolean = { false }): StagedCopyEvidence =
        revalidateObserved(openStage,evidence,cancelled,null)

    /** Byte-count progress is observational only; final digest and close still govern success. */
    internal fun revalidateObserved(openStage: () -> InputStream, evidence: StagedCopyEvidence,
                                    cancelled: () -> Boolean,
                                    progress: ((TransferProgress) -> Unit)?): StagedCopyEvidence {
        checkCancellation(cancelled)
        val buffer = ByteArray(BUFFER_SIZE)
        try {
            val (count, hash) = openStage().use {
                if (progress == null) scan(it,evidence.bytes,buffer,cancelled)
                else {
                    progress(TransferProgress(TransferPass.READBACK,0,evidence.bytes))
                    scan(it,evidence.bytes,buffer,cancelled) { count ->
                        progress(TransferProgress(TransferPass.READBACK,count,evidence.bytes))
                    }
                }
            }
            checkCancellation(cancelled)
            if (count != evidence.bytes || hex(hash) != evidence.sha256) {
                throw IOException("Historical stage evidence mismatch")
            }
            return evidence
        } finally { buffer.fill(0) }
    }

    @Throws(IOException::class)
    fun verify(
        openSource: () -> InputStream,
        openStage: () -> OutputStream,
        reopenStage: () -> InputStream,
        maxBytes: Long,
        expectedBytes: Long? = null,
        cancelled: () -> Boolean = { false }
    ): StagedCopyEvidence = verifyObserved(openSource, openStage, reopenStage, maxBytes,
        expectedBytes, {}, cancelled)

    internal fun verifyObserved(
        openSource: () -> InputStream,
        openStage: () -> OutputStream,
        reopenStage: () -> InputStream,
        maxBytes: Long,
        expectedBytes: Long?,
        progress: (TransferProgress) -> Unit,
        cancelled: () -> Boolean
    ): StagedCopyEvidence {
        require(maxBytes >= 0 && (expectedBytes == null || expectedBytes >= 0))
        if (expectedBytes != null && expectedBytes > maxBytes) throw IOException("Size exceeds staging budget")
        val buffer = ByteArray(BUFFER_SIZE)
        try {
            checkCancellation(cancelled)
            val (count, sourceHash) = openSource().use { input ->
                checkCancellation(cancelled)
                openStage().use { output ->
                    progress(TransferProgress(TransferPass.COPY, 0, expectedBytes))
                    scan(input, expectedBytes ?: maxBytes, buffer, cancelled, output) {
                        progress(TransferProgress(TransferPass.COPY, it, expectedBytes))
                    }
                }
            }
            checkCancellation(cancelled)
            if (expectedBytes != null && count != expectedBytes) throw IOException("Source size changed")
            val (actualCount, actualHash) = reopenStage().use { input ->
                progress(TransferProgress(TransferPass.READBACK, 0, count))
                scan(input, count, buffer, cancelled) { progress(TransferProgress(TransferPass.READBACK, it, count)) }
            }
            checkCancellation(cancelled)
            if (actualCount != count || !MessageDigest.isEqual(sourceHash, actualHash)) {
                throw IOException("Staging verification failed")
            }
            return StagedCopyEvidence(count, hex(sourceHash))
        } finally { buffer.fill(0) }
    }
}
