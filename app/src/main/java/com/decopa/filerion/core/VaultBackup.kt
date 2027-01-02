package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

/** Candidate portable framing, not an admitted public format. Fixed header,
 * encrypted recovery record, encrypted manifest, then ciphertext objects in
 * authenticated manifest order. No names, paths, compression or raw secrets.
 * The header is only framing; identity and membership require authentication. */
internal object VaultBackup {
    internal const val MAGIC = 0x464C5242 // FLRB
    internal const val VERSION: Byte = 1
    internal const val HEADER_BYTES = 9

    fun prefix(recovery: ByteArray, manifest: ByteArray): ByteArray {
        require(recovery.size == VaultRecovery.RECORD_BYTES)
        require(manifest.size in VaultManifest.encodedSize(0)..VaultManifest.MAX_BYTES)
        return ByteBuffer.allocate(HEADER_BYTES + recovery.size + manifest.size)
            .putInt(MAGIC).put(VERSION).putInt(manifest.size)
            .put(recovery).put(manifest).array()
    }

    /** One open object at a time. Each exact ciphertext length and SHA-256
     * must match its authenticated receipt before the next object starts.
     * No successful EOF for partial/corrupt objects. Early close never opens
     * later files. Caller must keep the source owner locked until consumed. */
    internal class Source(
        prefix: ByteArray,
        private val entries: List<VaultStoredObject>,
        private val openObject: (VaultStoredObject) -> InputStream,
        private val cancelled: () -> Boolean
    ) : InputStream() {
        private val header = ByteArrayInputStream(prefix)
        private var index = 0
        private var current: InputStream? = null
        private var remaining = 0L
        private var digest: MessageDigest? = null
        private var closed = false
        private var failed = false
        private val single = ByteArray(1)

        private fun check() {
            if (closed || failed) throw IOException("Backup source inactive")
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }

        override fun read(): Int {
            val n = read(single, 0, 1)
            return if (n == -1) -1 else single[0].toInt() and 255
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (off < 0 || len < 0 || off > b.size - len) throw IndexOutOfBoundsException()
            try {
                return readObserved(b,off,len)
            } catch (failure: Exception) {
                // The stream is not a retryable operation. A read, close,
                // hash or cancellation failure must never become a valid EOF.
                failed = true
                val input = current
                current = null
                digest = null
                try { input?.close() } catch (cleanup: Exception) {
                    if (cleanup !== failure) failure.addSuppressed(cleanup)
                }
                throw failure
            }
        }

        private fun readObserved(b: ByteArray,off: Int,len: Int): Int {
            check()
            if (len == 0) return 0
            val initial = header.read(b, off, len)
            if (initial > 0) return initial
            while (index < entries.size) {
                check()
                val entry = entries[index]
                if (current == null) {
                    remaining = entry.ciphertextBytes
                    digest = MessageDigest.getInstance("SHA-256")
                    current = openObject(entry)
                }
                val input = current ?: throw IOException("Backup source unavailable")
                val hash = digest ?: throw IOException("Backup source unavailable")
                if (remaining == 0L) {
                    if (input.read() != -1) throw IOException("Backup object length changed")
                    check()
                    val observed = hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
                    if (observed != entry.evidence.sha256) throw IOException("Backup object changed")
                    current = null
                    digest = null
                    input.close()
                    check()
                    index++
                    continue
                }
                val request = minOf(remaining, len.toLong()).toInt()
                val n = input.read(b, off, request)
                check()
                if (n <= 0 || n > request) throw IOException("Backup object incomplete")
                hash.update(b, off, n)
                remaining -= n
                return n
            }
            check()
            return -1
        }

        override fun close() {
            if (closed) return
            closed = true
            val input = current
            current = null
            digest = null
            input?.close()
        }
    }
}
