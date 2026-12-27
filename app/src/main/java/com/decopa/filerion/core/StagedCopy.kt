package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.security.MessageDigest

data class StagedCopyEvidence(val bytes: Long, val sha256: String)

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

    @Throws(IOException::class)
    fun verify(
        openSource: () -> InputStream,
        openStage: () -> OutputStream,
        reopenStage: () -> InputStream,
        maxBytes: Long,
        expectedBytes: Long? = null,
        cancelled: () -> Boolean = { false }
    ): StagedCopyEvidence {
        require(maxBytes >= 0 && (expectedBytes == null || expectedBytes >= 0))
        if (expectedBytes != null && expectedBytes > maxBytes) throw IOException("Size exceeds staging budget")
        fun checkCancellation() {
            if (cancelled() || Thread.currentThread().isInterrupted) {
                throw Cancelled()
            }
        }
        val buffer = ByteArray(BUFFER_SIZE)
        fun scan(input: InputStream, limit: Long, output: OutputStream? = null): Pair<Long, ByteArray> {
            val digest = MessageDigest.getInstance("SHA-256")
            var count = 0L
            while (true) {
                checkCancellation()
                val remaining = limit - count
                val request = if (remaining >= buffer.size) buffer.size else remaining.toInt() + 1
                val n = input.read(buffer, 0, request)
                checkCancellation()
                if (n == -1) break
                if (n <= 0 || n > request) throw IOException("Invalid stream progress")
                if (n.toLong() > remaining) throw IOException("Size exceeds staging bound")
                output?.write(buffer, 0, n)
                digest.update(buffer, 0, n)
                count += n
            }
            return count to digest.digest()
        }
        checkCancellation()
        val (count, sourceHash) = openSource().use { input ->
            checkCancellation()
            openStage().use { output ->
                scan(input, expectedBytes ?: maxBytes, output)
            }
        }
        checkCancellation()
        if (expectedBytes != null && count != expectedBytes) throw IOException("Source size changed")
        val (actualCount, actualHash) = reopenStage().use { scan(it, count) }
        checkCancellation()
        if (actualCount != count || !MessageDigest.isEqual(sourceHash, actualHash)) {
            throw IOException("Staging verification failed")
        }
        return StagedCopyEvidence(count, sourceHash.joinToString("") { "%02x".format(it.toInt() and 0xff) })
    }
}
