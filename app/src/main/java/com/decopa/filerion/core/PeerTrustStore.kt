package com.decopa.filerion.core

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One explicitly enrolled peer, in a dedicated trusted app-private directory.
 * Future Android owner must use noBackupFilesDir and a single process/instance,
 * never a provider/user-selected path. This is not tamper-proof against an
 * attacker with app-private write access, nor a key store or enrollment UI.
 * No private keys, tokens, names or network endpoints are persisted here.
 * Never automatically replace trust, repair corruption or restore from backup.
 */
internal class PeerTrustStore(private val directory: Path) {
    companion object {
        private const val MAGIC = 0x464c5254 // FLRT
        private const val VERSION = 1
        private const val HEADER = 4+1+4+32
        private const val MAX_RECORD = HEADER+PeerCertificateEnrollment.MAX_DER_BYTES
    }

    private val path = directory.resolve("peer.trust")
    private var active: Binding? = null

    /**
     * Identity-bound, single-use authority for a trusted foreground controller.
     * A stored certificate is not itself transfer consent. The controller still
     * needs a separate grant or receive consent and must build the TLS context
     * from this exact record. No callbacks or socket I/O under the store lock.
     */
    internal inner class Binding internal constructor(val record: Record) : AutoCloseable {
        private val revoked = AtomicBoolean(false)
        private var claimed = false

        internal fun claim(): Boolean = synchronized(this@PeerTrustStore) {
            if (active !== this || revoked.get() || claimed) false
            else { claimed = true; true }
        }

        fun isRevoked(): Boolean = revoked.get()

        override fun close() {
            synchronized(this@PeerTrustStore) {
                revoked.set(true)
                if (active === this) active = null
            }
        }

        override fun toString(): String = "PeerTrustStore.Binding(redacted)"
    }

    /** One outstanding binding per store; never revive a prior binding. */
    @Synchronized fun bind(): Binding? {
        if (active != null) return null
        val record = read() ?: return null
        return Binding(record).also { active = it }
    }

    init {
        Files.createDirectories(directory)
        require(Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS))
    }

    internal class Record internal constructor(val certificate: X509Certificate,
                                               private val digest: ByteArray) {
        fun fingerprint(): ByteArray = digest.copyOf()
        override fun toString(): String = "PeerTrustStore.Record(redacted)"
    }

    private data class Raw(val der: ByteArray,val pin: ByteArray)

    /** No automatic fallback to an empty store after an invalid record. */
    @Synchronized fun read(): Record? {
        val raw = readRaw() ?: return null
        val cert = PeerCertificateEnrollment.verify(raw.der,raw.pin)
            ?: throw IOException("Stored peer certificate rejected")
        return Record(cert,raw.pin)
    }

    /** Observe the exact foreground authority inside the serialized mutation.
     * This is cooperative, not an atomic lock spanning OS key/file effects.
     * A completed move or deletion cannot be rolled back by cancellation. */
    private fun checkAuthority(cancelled: () -> Boolean) {
        if (Thread.currentThread().isInterrupted ||
            (try { cancelled() } catch (_: Exception) { true }))
            throw StagedCopy.Cancelled()
    }

    /** The fingerprint must be independently verified by explicit owner action. */
    @Synchronized fun enroll(der: ByteArray, independentlyVerifiedSha256: String,
                             cancelled: () -> Boolean = { false }): Record {
        checkAuthority(cancelled)
        if (!Files.notExists(path,LinkOption.NOFOLLOW_LINKS))
            throw IOException("Existing peer trust must be explicitly removed")
        val cert = PeerCertificateEnrollment.approve(der,independentlyVerifiedSha256)
            ?: throw IOException("Peer enrollment rejected")
        val snapshot = cert.encoded
        val pin = MessageDigest.getInstance("SHA-256").digest(snapshot)
        val bytes = ByteBuffer.allocate(HEADER+snapshot.size)
            .putInt(MAGIC).put(VERSION.toByte()).putInt(snapshot.size)
            .put(pin).put(snapshot).array()
        checkAuthority(cancelled)
        val temp = Files.createTempFile(directory,".peer-trust-",".tmp")
        try {
            FileChannel.open(temp,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS).use { channel ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) {
                    checkAuthority(cancelled)
                    if (channel.write(buffer) <= 0) throw IOException("Incomplete trust record write")
                }
                channel.force(true)
            }
            // Single trusted owner; no concurrent external modifications allowed.
            if (!Files.notExists(path,LinkOption.NOFOLLOW_LINKS))
                throw IOException("Peer trust changed")
            checkAuthority(cancelled)
            Files.move(temp,path,StandardCopyOption.ATOMIC_MOVE)
            val record = read() ?: throw IOException("Peer trust record missing")
            if (!MessageDigest.isEqual(record.fingerprint(),pin) ||
                !record.certificate.encoded.contentEquals(snapshot))
                throw IOException("Peer trust readback mismatch")
            return record
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    /**
     * Explicit removal of the exact known record, including an expired peer.
     * Revoke the active binding before deletion; the enrolled TLS carrier
     * observes this flag even during blocked I/O. A failed deletion does not
     * restore the revoked binding. A damaged record is not silently removed.
     */
    @Synchronized fun forget(expectedFingerprint: ByteArray,
                             cancelled: () -> Boolean = { false }): Boolean {
        checkAuthority(cancelled)
        if (expectedFingerprint.size != 32) return false
        val raw = readRaw() ?: return false
        if (!MessageDigest.isEqual(raw.pin,expectedFingerprint)) return false
        checkAuthority(cancelled)
        active?.close()
        // A late denial may retire a binding without removing the trust
        // record. Never revive the retired binding.
        checkAuthority(cancelled)
        Files.delete(path)
        return true
    }

    private fun readRaw(): Raw? {
        if (Files.notExists(path,LinkOption.NOFOLLOW_LINKS)) return null
        if (!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))
            throw IOException("Invalid peer trust entry")
        val bytes = Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS).use { input ->
            val buffer = ByteArray(MAX_RECORD+1)
            var count = 0
            while (count < buffer.size) {
                val n = input.read(buffer,count,buffer.size-count)
                if (n < 0) break
                if (n == 0 || n > buffer.size-count) throw IOException("Invalid trust record read")
                count += n
            }
            if (count !in HEADER+1..MAX_RECORD) throw IOException("Invalid trust record size")
            buffer.copyOf(count)
        }
        val buffer = ByteBuffer.wrap(bytes)
        if (buffer.int != MAGIC || buffer.get().toInt() != VERSION)
            throw IOException("Unknown trust record format")
        val size = buffer.int
        if (size !in 1..PeerCertificateEnrollment.MAX_DER_BYTES || bytes.size != HEADER+size)
            throw IOException("Invalid trust record length")
        val pin = ByteArray(32).also { buffer.get(it) }
        val der = ByteArray(size).also { buffer.get(it) }
        val digest = MessageDigest.getInstance("SHA-256").digest(der)
        if (!MessageDigest.isEqual(pin,digest)) throw IOException("Trust record digest mismatch")
        return Raw(der,pin)
    }
}
