package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.UUID

/** Internal object context, not an admitted persistent format.
 * Expected identity/length must come from authorized metadata, not the
 * ciphertext under inspection. Replaying an old approved context is possible. */
internal data class VaultObjectContext(
    val vault: UUID, val generation: Long, val objectId: UUID,
    val revision: Long, val plaintextBytes: Long
) {
    init {
        require(generation > 0 && revision > 0 && plaintextBytes >= 0)
    }

    internal fun aad(): ByteArray = ByteBuffer.allocate(4 + 1 + 16 + 8 + 16 + 8 + 8)
        .putInt(0x464C524F).put(1.toByte()) // FLRO internal context v1
        .putLong(vault.mostSignificantBits).putLong(vault.leastSignificantBits)
        .putLong(generation)
        .putLong(objectId.mostSignificantBits).putLong(objectId.leastSignificantBits)
        .putLong(revision).putLong(plaintextBytes).array()
}

/** Trusted, independently admitted streaming AEAD adapter. It owns neither
 * authorization nor publication. Closing encrypting stream must finalize the
 * ciphertext; decrypting stream must authenticate final EOF, including empty
 * objects. No implementation is enabled in the standard app yet. */
internal interface VaultObjectCipher {
    fun encrypting(sink: OutputStream, aad: ByteArray): OutputStream
    fun decrypting(source: InputStream, aad: ByteArray): InputStream
}

/** Trusted same-object private staging adapter. openNewCiphertext must refuse
 * pre-existing entries; reopenCiphertext must refer to that exact stage.
 * No path supplied by untrusted metadata. Nothing here authorizes publication,
 * replacement or deletion; partial/failed stages must be kept uncommitted. */
internal interface VaultEncryptedStage {
    fun openNewCiphertext(): OutputStream
    fun reopenCiphertext(): InputStream
}

/** No plaintext file or public output. Full authenticated readback and exact
 * length/hash comparison are required for a receipt. This boundary provides
 * bounded caller memory, not the cipher provider's total memory or integrity
 * guarantees. No replay protection, durability or source-removal authority. */
internal object VaultObjectStreams {
    private const val BUFFER = 64 * 1024
    internal const val MAX_PREVIEW_BYTES = 256 * 1024
    internal const val MAX_PREVIEW_CIPHERTEXT_BYTES = 512L * 1024
    private fun rejected() = IOException("Vault object unavailable")

    private inline fun <T> checked(action: () -> T): T = try {
        action()
    } catch (failure: StagedCopy.Cancelled) {
        throw failure
    } catch (_: GeneralSecurityException) {
        throw rejected()
    } catch (_: IOException) {
        throw rejected()
    } catch (_: RuntimeException) {
        throw rejected()
    }

    private fun check(cancelled: () -> Boolean) {
        if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
    }

    // Scan with one bounded plaintext buffer, including an extra-byte EOF
    // probe at the expected length. No arithmetic overflow at Long.MAX_VALUE.
    private fun scan(input: InputStream, length: Long, buffer: ByteArray,
                     cancelled: () -> Boolean, output: OutputStream? = null): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        var remaining = length
        while (true) {
            check(cancelled)
            val request = if (remaining >= buffer.size) buffer.size else remaining.toInt() + 1
            val n = input.read(buffer, 0, request)
            check(cancelled)
            if (n == -1) break
            if (n <= 0 || n > request || n.toLong() > remaining) throw rejected()
            output?.write(buffer, 0, n)
            digest.update(buffer, 0, n)
            remaining -= n
        }
        if (remaining != 0L) throw rejected()
        return digest.digest()
    }

    /** Ciphertext output is bounded before each write. A rejected write may
     * leave a partial private stage, never a successful receipt. */
    private class BoundedSink(private val sink: OutputStream, limit: Long) : OutputStream() {
        private var remaining = limit
        override fun write(b: Int) {
            if (remaining == 0L) throw IOException("Ciphertext budget exceeded")
            sink.write(b)
            remaining--
        }
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (off < 0 || len < 0 || off > b.size - len || len.toLong() > remaining)
                throw IOException("Ciphertext budget exceeded")
            sink.write(b, off, len)
            remaining -= len
        }
        override fun flush() = sink.flush()
        // Outer owner closes the underlying sink exactly once.
        override fun close() = flush()
    }

    private class BoundedSource(private val source: InputStream, private val limit: Long) : InputStream() {
        private var remaining = limit
        private var eof = false
        private val digest = MessageDigest.getInstance("SHA-256")
        override fun read(): Int {
            val n = source.read()
            if (n == -1) { eof = true; return n }
            if (n !in 0..255 || remaining == 0L) throw IOException("Ciphertext budget exceeded")
            remaining--
            digest.update(n.toByte())
            return n
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (off < 0 || len < 0 || off > b.size - len) throw IOException("Invalid read")
            if (len == 0) return 0
            if (remaining == 0L) return read()
            val request = minOf(remaining, len.toLong()).toInt()
            val n = source.read(b, off, request)
            if (n == -1) { eof = true; return n }
            if (n <= 0 || n > request) throw IOException("Invalid read")
            remaining -= n
            digest.update(b, off, n)
            return n
        }
        fun evidence(): StagedCopyEvidence {
            requireEnd()
            return StagedCopyEvidence(limit - remaining,
                digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) })
        }
        private fun requireEnd() {
            // If the AEAD adapter ended without consuming physical EOF, reject
            // any trailing raw ciphertext instead of silently ignoring it.
            if (!eof && read() != -1) throw IOException("Trailing ciphertext")
        }
        override fun close() {} // outer owner closes
    }

    /** Returns only the observed ciphertext length and digest, after final
     * stream authentication, close and plaintext readback comparison.
     * Caller independently sets storage quota and a cipher-specific upper bound. */
    fun sealVerified(context: VaultObjectContext, maxCiphertextBytes: Long,
                     cipher: VaultObjectCipher, stage: VaultEncryptedStage,
                     openPlaintext: () -> InputStream,
                     cancelled: () -> Boolean = { false }) = checked {
        if (maxCiphertextBytes <= context.plaintextBytes) throw rejected()
        check(cancelled)
        val buffer = ByteArray(BUFFER)
        try {
            val written = openPlaintext().use { input ->
                check(cancelled)
                stage.openNewCiphertext().use { raw ->
                    val bounded = BoundedSink(raw, maxCiphertextBytes)
                    cipher.encrypting(bounded, context.aad()).use { encrypted ->
                        scan(input, context.plaintextBytes, buffer, cancelled, encrypted)
                    }
                }
            }
            check(cancelled)
            val observed = readback(context, maxCiphertextBytes, cipher,
                stage::reopenCiphertext, buffer, cancelled)
            check(cancelled)
            if (!MessageDigest.isEqual(written, observed.first)) throw rejected()
            if (observed.second.bytes <= context.plaintextBytes) throw rejected()
            observed.second
        } finally { buffer.fill(0) }
    }

    /** Same readback path for sealing and inventory verification. Both exact
     * plaintext length and physical ciphertext EOF must be authenticated;
     * the encrypted hash/count cover bytes actually consumed by the adapter. */
    private fun readback(context: VaultObjectContext, limit: Long, cipher: VaultObjectCipher,
                         openCiphertext: () -> InputStream, buffer: ByteArray,
                         cancelled: () -> Boolean, output: OutputStream? = null): Pair<ByteArray, StagedCopyEvidence> =
        openCiphertext().use { raw ->
            val bounded = BoundedSource(raw, limit)
            val plainDigest = cipher.decrypting(bounded, context.aad()).use { decrypted ->
                scan(decrypted, context.plaintextBytes, buffer, cancelled, output)
            }
            check(cancelled)
            plainDigest to bounded.evidence()
        }

    /** Read-only full verification against an independently authenticated
     * manifest entry. Returns no plaintext or prefix and grants no export,
     * freshness, deletion or publication authority. */
    fun verifyStored(expected: VaultStoredObject, cipher: VaultObjectCipher,
                     openCiphertext: () -> InputStream,
                     cancelled: () -> Boolean = { false }): Unit = checked {
        check(cancelled)
        val buffer = ByteArray(BUFFER)
        try {
            val observed = readback(expected.context, expected.ciphertextBytes,
                cipher, openCiphertext, buffer, cancelled)
            check(cancelled)
            if (observed.second != expected.evidence) throw rejected()
        } finally { buffer.fill(0) }
    }

    /** Explicit small-object plaintext read. No streaming prefix escapes, no
     * disk cache, no publication. Exact length, full authenticated EOF,
     * ciphertext evidence and successful close before returning owned bytes.
     * Caller must wipe the returned array on every exit. */
    fun readSmallStored(expected: VaultStoredObject, cipher: VaultObjectCipher,
                        maxPlaintextBytes: Int, openCiphertext: () -> InputStream,
                        cancelled: () -> Boolean = { false }): ByteArray = checked {
        if (maxPlaintextBytes !in 0..MAX_PREVIEW_BYTES ||
            expected.context.plaintextBytes > maxPlaintextBytes ||
            expected.ciphertextBytes > MAX_PREVIEW_CIPHERTEXT_BYTES) throw rejected()
        check(cancelled)
        val buffer = ByteArray(BUFFER)
        val result = ByteArray(expected.context.plaintextBytes.toInt())
        var transferred = false
        try {
            var position = 0
            val output = object : OutputStream() {
                override fun write(b: Int) {
                    if (position >= result.size) throw rejected()
                    result[position++] = b.toByte()
                }
                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (off < 0 || len < 0 || off > b.size - len ||
                        len > result.size - position) throw rejected()
                    b.copyInto(result, position, off, off + len)
                    position += len
                }
            }
            val observed = readback(expected.context, expected.ciphertextBytes, cipher,
                openCiphertext, buffer, cancelled, output)
            try {
                check(cancelled)
                if (position != result.size || observed.second != expected.evidence) throw rejected()
                transferred = true
                result
            } finally { observed.first.fill(0) }
        } finally {
            buffer.fill(0)
            if (!transferred) result.fill(0)
        }
    }
}
