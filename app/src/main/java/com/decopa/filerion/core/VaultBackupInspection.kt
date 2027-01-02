package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.MessageDigest

/** A read-only candidate backup inspection. The preview is untrusted until
 * code authentication; even a successful check proves only the observed
 * ciphertext matches the authenticated inventory, not object AEAD validity,
 * freshness, restoration, durable storage, or authority to change a vault. */
internal object VaultBackupInspection {
    internal const val MAX_BYTES = 2L * 1024 * 1024 * 1024
    internal data class Preview(val manifest: VaultManifestId, val recovery: VaultRecoveryId,
                                val prefixSha256: String)
    internal data class Member(val id: java.util.UUID,val revision: Long,
                               val plaintextBytes: Long,val ciphertextBytes: Long)
    internal data class Result(val objects: Int, val checkedBytes: Long,
                               val declaredPlaintextBytes: Long,val backupSha256: String,
                               val members: List<Member>)
    private data class Prefix(val preview: Preview, val record: ByteArray, val manifest: ByteArray,
                              val bytes: Long)

    private fun rejected() = IOException("Vault backup inspection unavailable")
    private inline fun <T> checked(action: () -> T): T = try { action() }
    catch (failure: StagedCopy.Cancelled) { throw failure }
    catch (_: IOException) { throw rejected() }
    catch (_: GeneralSecurityException) { throw rejected() }
    catch (_: SecurityException) { throw SecurityException("Vault backup access denied") }
    catch (_: RuntimeException) { throw rejected() }

    private fun check(cancelled: () -> Boolean) {
        if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
    }

    private fun read(input: InputStream, size: Int, cancelled: () -> Boolean): ByteArray {
        val bytes = ByteArray(size)
        var offset = 0
        while (offset < size) {
            check(cancelled)
            val n = input.read(bytes, offset, size - offset)
            check(cancelled)
            if (n <= 0 || n > size - offset) throw rejected()
            offset += n
        }
        return bytes
    }

    private fun hex(bytes: ByteArray): String {
        val alphabet = "0123456789abcdef"
        return CharArray(bytes.size * 2).also { chars ->
            for (i in bytes.indices) {
                val value = bytes[i].toInt() and 255
                chars[i * 2] = alphabet[value ushr 4]
                chars[i * 2 + 1] = alphabet[value and 15]
            }
        }.concatToString()
    }

    private fun prefix(input: InputStream, limit: Long, cancelled: () -> Boolean,
                       whole: MessageDigest? = null): Prefix {
        if (limit !in 1..MAX_BYTES || limit < VaultBackup.HEADER_BYTES) throw rejected()
        val raw = read(input, VaultBackup.HEADER_BYTES, cancelled)
        val h = ByteBuffer.wrap(raw)
        if (h.int != VaultBackup.MAGIC || h.get() != VaultBackup.VERSION) throw rejected()
        val size = h.int
        if (size !in VaultManifest.encodedSize(0)..VaultManifest.MAX_BYTES) throw rejected()
        val bytes = raw.size.toLong() + VaultRecovery.RECORD_BYTES + size
        if (bytes > limit) throw rejected()
        val record = read(input, VaultRecovery.RECORD_BYTES, cancelled)
        val manifest = read(input, size, cancelled)
        val recovery = VaultRecovery.inspect(record)
        val id = VaultManifest.inspect(manifest)
        if (recovery.vault != id.vault || recovery.generation != id.generation) throw rejected()
        val hash = MessageDigest.getInstance("SHA-256")
        hash.update(raw)
        hash.update(record)
        hash.update(manifest)
        whole?.update(raw)
        whole?.update(record)
        whole?.update(manifest)
        return Prefix(Preview(id, recovery, hex(hash.digest())), record, manifest, bytes)
    }

    fun inspect(open: () -> InputStream, cancelled: () -> Boolean = { false }): Preview = checked {
        check(cancelled)
        val result = open().use { prefix(it, MAX_BYTES, cancelled).preview }
        check(cancelled)
        result
    }

    /** Foreground provider entry points: no cached permission or escaped
     * descriptor. Observe current access before/after each stream operation
     * and reject an observed denial even if permission later returns. */
    fun inspectScoped(checkAccess: () -> Unit,open: () -> InputStream,
                      cancelled: () -> Boolean = { false }): Preview =
        checked {
            ScopedInputObservation.consume({
                check(cancelled)
                checkAccess()
                check(cancelled)
            },open) { scoped -> inspect(scoped,cancelled) }
        }

    fun verifyScoped(expected: Preview,entered: CharArray,limit: Long,
                     checkAccess: () -> Unit,open: () -> InputStream,
                     cancelled: () -> Boolean = { false },
                     progress: (TransferProgress) -> Unit = {}): Result {
        try {
            return checked {
                ScopedInputObservation.consume({
                    check(cancelled)
                    checkAccess()
                    check(cancelled)
                },open) { scoped ->
                    verifyObserved(expected,entered,limit,scoped,cancelled,progress)
                }
            }
        } finally {
            // Scope admission can fail before verifyObserved consumes it.
            entered.fill('\u0000')
        }
    }

    /** Reopen the selected source and require the exact reviewed prefix.
     * The caller owns the code buffer, which is consumed on every exit. */
    fun verify(expected: Preview, entered: CharArray, limit: Long, open: () -> InputStream,
               cancelled: () -> Boolean = { false }): Result =
        verifyObserved(expected,entered,limit,open,cancelled) {}

    /** Counts bytes from the authenticated expected framing, not provider
     * metadata. A full count still requires object hashes, EOF and close. */
    fun verifyObserved(expected: Preview, entered: CharArray, limit: Long, open: () -> InputStream,
                       cancelled: () -> Boolean, progress: (TransferProgress) -> Unit): Result {
        try {
            return checked {
                check(cancelled)
                val result = open().use { input ->
                    val whole = MessageDigest.getInstance("SHA-256")
                    val p = prefix(input, limit, cancelled,whole)
                    if (p.preview != expected) throw rejected()
                    val secret = VaultRecoveryCode.decode(entered) ?: throw rejected()
                    val key = try { VaultRecovery.open(expected.recovery, p.record, secret) }
                    finally { secret.fill(0); entered.fill('\u0000') }
                    val entries = try { VaultManifest.open(expected.manifest, key, p.manifest) }
                    finally { key.fill(0) }
                    var remaining = limit - p.bytes
                    var declaredPlaintext = 0L
                    for (entry in entries) {
                        check(cancelled)
                        if (entry.ciphertextBytes > remaining) throw rejected()
                        remaining -= entry.ciphertextBytes
                        // Authenticated declared length, not a decryption result.
                        // The ciphertext budget also bounds this sum.
                        declaredPlaintext += entry.context.plaintextBytes
                    }
                    val total = limit - remaining
                    var observed = p.bytes
                    check(cancelled)
                    progress(TransferProgress(TransferPass.READBACK,observed,total))
                    val buffer = ByteArray(64 * 1024)
                    try {
                        for (entry in entries) {
                            val digest = MessageDigest.getInstance("SHA-256")
                            var left = entry.ciphertextBytes
                            while (left > 0) {
                                check(cancelled)
                                val request = minOf(left, buffer.size.toLong()).toInt()
                                val n = input.read(buffer, 0, request)
                                check(cancelled)
                                if (n <= 0 || n > request) throw rejected()
                                digest.update(buffer, 0, n)
                                whole.update(buffer,0,n)
                                left -= n
                                observed += n
                                progress(TransferProgress(TransferPass.READBACK,observed,total))
                                check(cancelled)
                            }
                            if (hex(digest.digest()) != entry.evidence.sha256) throw rejected()
                        }
                        check(cancelled)
                        if (input.read() != -1) throw rejected()
                    } finally { buffer.fill(0) }
                    // Retain only bounded authenticated metadata, never plaintext,
                    // a data key, recovery code or object ciphertext. The outer
                    // stream must still close and cancellation must be checked.
                    Result(entries.size,total,declaredPlaintext,hex(whole.digest()),
                        java.util.Collections.unmodifiableList(entries.map {
                            Member(it.context.objectId,it.context.revision,
                                it.context.plaintextBytes,it.ciphertextBytes)
                        }))
                }
                check(cancelled)
                result
            }
        } finally { entered.fill('\u0000') }
    }
}
