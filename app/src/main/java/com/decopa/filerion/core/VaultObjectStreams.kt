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

    private class BoundedSource(private val source: InputStream, limit: Long) : InputStream() {
        private var remaining = limit
        private var eof = false
        override fun read(): Int {
            val n = source.read()
            if (n == -1) { eof = true; return n }
            if (n !in 0..255 || remaining == 0L) throw IOException("Ciphertext budget exceeded")
            remaining--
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
            return n
        }
        fun requireEnd() {
            // If the AEAD adapter ended without consuming physical EOF, reject
            // any trailing raw ciphertext instead of silently ignoring it.
            if (!eof && read() != -1) throw IOException("Trailing ciphertext")
        }
        override fun close() {} // outer owner closes
    }

    /** Returns no plaintext or plaintext hash; the caller receives success only
     * after final stream authentication, close and readback comparison.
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
            val observed = stage.reopenCiphertext().use { raw ->
                val bounded = BoundedSource(raw, maxCiphertextBytes)
                val digest = cipher.decrypting(bounded, context.aad()).use { decrypted ->
                    scan(decrypted, context.plaintextBytes, buffer, cancelled)
                }
                bounded.requireEnd()
                digest
            }
            check(cancelled)
            if (!MessageDigest.isEqual(written, observed)) throw rejected()
        } finally { buffer.fill(0) }
    }
}
