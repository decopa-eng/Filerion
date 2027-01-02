package com.decopa.filerion.core

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.*
import java.security.GeneralSecurityException

/** Exclusive publication of small encrypted device records, only inside an
 * app-owned directory with a trusted parent and a single app writer.
 * No overwrite, deletion of old records, enumeration-based freshness,
 * recovery of pending files, or fallback when hard links are unsupported.
 * A failure after linking is uncertain: preserve the record for explicit
 * reconciliation. File force is not proof of directory/power-loss durability. */
internal class VaultDeviceRecordStore(
    private val directory: Path,
    private val keys: VaultDeviceKeys,
    private val profile: java.util.UUID? = null
) {
    private fun rejected() = IOException("Vault record unavailable")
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

    private fun requireDirectory() {
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw rejected()
    }

    private fun initializeForPublication() {
        try { Files.createDirectory(directory) }
        catch (_: FileAlreadyExistsException) { /* validate exact directory below */ }
        requireDirectory()
    }

    private fun stem(slot: VaultDeviceSlot) = "${slot.vault}.${slot.generation}.${slot.id}"
    private fun finalPath(slot: VaultDeviceSlot) = directory.resolve(stem(slot) + ".record")
    private fun pendingPath(slot: VaultDeviceSlot) = directory.resolve(stem(slot) + ".pending")

    private fun readExact(path: Path, slot: VaultDeviceSlot): ByteArray {
        val size = VaultDeviceRecord.encodedSize(slot)
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) throw rejected()
        // One extra byte distinguishes exact length from a trailing payload.
        val buffer = ByteBuffer.allocate(size + 1)
        FileChannel.open(path, READ, NOFOLLOW_LINKS).use { channel ->
            while (buffer.hasRemaining()) {
                val count = channel.read(buffer)
                if (count < 0) break
                if (count == 0) throw rejected()
            }
        }
        if (buffer.position() != size) throw rejected()
        return buffer.array().copyOf(size)
    }

    private fun check(cancelled: () -> Boolean) {
        if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
    }

    private fun authenticate(slot: VaultDeviceSlot, encoded: ByteArray,cancelled: () -> Boolean) {
        keys.openRecord(slot, encoded,cancelled).fill(0)
        check(cancelled)
    }

    private fun requireVacant(path: Path) {
        if (!Files.notExists(path, NOFOLLOW_LINKS)) throw rejected()
    }

    // Conservative bounded entry count; no unbounded directory inventory.
    // This is not a complete vault or keystore quota.
    private fun admit() {
        Files.newDirectoryStream(directory).use { entries ->
            var count = 0
            for (ignored in entries) {
                if (++count > MAX_ENTRIES - 2) throw rejected()
            }
        }
    }

    @Synchronized
    fun publish(expected: VaultDeviceSlot, record: VaultDeviceRecord,
                cancelled: () -> Boolean = { false }) = checked {
        check(cancelled)
        if (expected.profile != profile || record.slot != expected) throw rejected()
        val encoded = record.encode()
        authenticate(expected, encoded,cancelled)
        initializeForPublication()
        val target = finalPath(expected)
        val pending = pendingPath(expected)
        requireVacant(target)
        requireVacant(pending)
        admit()
        check(cancelled)
        // CREATE_NEW is atomic. Never truncate a pre-existing pending record.
        FileChannel.open(pending, CREATE_NEW, WRITE, NOFOLLOW_LINKS).use { channel ->
            val buffer = ByteBuffer.wrap(encoded)
            while (buffer.hasRemaining()) {
                check(cancelled)
                if (channel.write(buffer) <= 0) throw rejected()
            }
            channel.force(true)
        }
        if (!readExact(pending,expected).contentEquals(encoded)) throw rejected()
        // Same-directory hard link gives exclusive publication of complete bytes.
        // Do not use a potentially replacing ATOMIC_MOVE or copy fallback.
        check(cancelled)
        Files.createLink(target, pending)
        check(cancelled)
        val observed = readExact(target,expected)
        if (!observed.contentEquals(encoded) || !Files.isSameFile(pending, target))
            throw rejected()
        authenticate(expected, observed,cancelled)
        check(cancelled)
        // Only remove the exact owned staging name after successful verification.
        // If cleanup fails, report uncertainty and preserve the final name.
        Files.delete(pending)
        check(cancelled)
    }

    /** Preflight record vacancy before irreversible fresh key provisioning.
     * Failure may leave an orphan alias or an uncertain record; never retry
     * or delete automatically. Caller must first verify the entire snapshot. */
    @Synchronized
    fun provision(expected: VaultDeviceSlot, dataKey: ByteArray,
                  cancelled: () -> Boolean = { false }): Unit = checked {
        check(cancelled)
        if (expected.profile != profile || dataKey.size != 32) throw rejected()
        initializeForPublication()
        requireVacant(finalPath(expected))
        requireVacant(pendingPath(expected))
        admit()
        check(cancelled)
        val record = keys.createRecord(expected,dataKey,cancelled)
        check(cancelled)
        publish(expected,record,cancelled)
    }

    /** Only the explicitly expected final name may be opened. A pending name
     * is never an authority. The caller owns the returned plaintext key. */
    @Synchronized
    fun open(expected: VaultDeviceSlot,
             cancelled: () -> Boolean = { false }): ByteArray = checked {
        check(cancelled)
        if (expected.profile != profile) throw rejected()
        requireDirectory()
        val encoded = readExact(finalPath(expected),expected)
        check(cancelled)
        keys.openRecord(expected,encoded,cancelled)
    }

    companion object { private const val MAX_ENTRIES = 1024 }
}
