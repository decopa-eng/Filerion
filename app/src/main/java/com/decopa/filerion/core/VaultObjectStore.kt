package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.security.GeneralSecurityException

/** Observed exclusive ciphertext publication, not manifest membership or
 * authority to expose/delete plaintext. No plaintext digest or path persisted. */
internal data class VaultStoredObject(val context: VaultObjectContext, val ciphertextBytes: Long)

/** Unwired private ciphertext store. Trusted app-private parent, one process
 * owner, no concurrent external writers; callers provide explicit workspace
 * and object budgets and an independently admitted cipher. No directory
 * scan grants recovery, freshness, or authorization. No replace, retry,
 * public export, plaintext file, or fallback on unsupported hard links.
 * File force is not a power-loss guarantee for directory entries. */
internal class VaultObjectStore(
    private val directory: Path,
    private val maxStoredBytes: Long,
    private val maxEntries: Int
) {
    init { require(maxStoredBytes > 0 && maxEntries in 2..65536) }
    private var active = false
    private fun rejected() = IOException("Vault object store unavailable")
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

    private fun initialize() {
        try { Files.createDirectory(directory) }
        catch (_: FileAlreadyExistsException) { /* validate below */ }
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw rejected()
    }

    private fun stem(context: VaultObjectContext) =
        "${context.vault}.${context.generation}.${context.objectId}.${context.revision}"

    private fun vacant(path: Path) {
        if (!Files.notExists(path, NOFOLLOW_LINKS)) throw rejected()
    }

    /** Bounded, conservative logical quota. Existing hard-link aliases count
     * separately. Reserve two names and two logical sizes for uncertain
     * publication; no destructive cleanup or reliance on free-space estimates. */
    private fun admit(bytes: Long, cancelled: () -> Boolean) {
        if (bytes > maxStoredBytes / 2) throw rejected()
        var remaining = maxStoredBytes - bytes * 2
        var count = 0
        Files.newDirectoryStream(directory).use { entries ->
            for (entry in entries) {
                check(cancelled)
                if (++count > maxEntries - 2) throw rejected()
                val attrs = Files.readAttributes(entry,
                    java.nio.file.attribute.BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                if (!attrs.isRegularFile || attrs.size() < 0 || attrs.size() > remaining)
                    throw rejected()
                remaining -= attrs.size()
            }
        }
    }

    private class DiskStage(private val path: Path) : VaultEncryptedStage {
        private var opened = false
        private var forced = false
        override fun openNewCiphertext(): OutputStream {
            if (opened) throw IOException("Stage already opened")
            val channel = FileChannel.open(path, CREATE_NEW, WRITE, NOFOLLOW_LINKS)
            opened = true
            val output = Channels.newOutputStream(channel)
            return object : OutputStream() {
                override fun write(b: Int) = output.write(b)
                override fun write(b: ByteArray, off: Int, len: Int) = output.write(b, off, len)
                override fun flush() = output.flush()
                override fun close() {
                    channel.use { it.force(true) }
                    forced = true
                }
            }
        }

        override fun reopenCiphertext(): InputStream {
            if (!forced || !Files.isRegularFile(path, NOFOLLOW_LINKS))
                throw IOException("Stage not ready")
            return Files.newInputStream(path, NOFOLLOW_LINKS)
        }
    }

    /** Stage, fully authenticate readback against the original plaintext, and
     * publish the same inode exclusively. If anything fails after linking,
     * preserve both names and report uncertainty. The future authenticated
     * manifest must separately admit a returned receipt; names alone are not
     * proof of a committed vault object. */
    @Synchronized
    fun seal(context: VaultObjectContext, maxCiphertextBytes: Long,
             cipher: VaultObjectCipher, openPlaintext: () -> InputStream,
             cancelled: () -> Boolean = { false }): VaultStoredObject = checked {
        if (active || maxCiphertextBytes <= context.plaintextBytes ||
            maxCiphertextBytes > maxStoredBytes / 2) throw rejected()
        active = true
        try {
            check(cancelled)
            initialize()
            val pending = directory.resolve(stem(context) + ".pending")
            val target = directory.resolve(stem(context) + ".object")
            vacant(target)
            vacant(pending)
            admit(maxCiphertextBytes, cancelled)
            VaultObjectStreams.sealVerified(context, maxCiphertextBytes, cipher,
                DiskStage(pending), openPlaintext, cancelled)
            if (!Files.isRegularFile(pending, NOFOLLOW_LINKS)) throw rejected()
            val size = Files.size(pending)
            if (size <= context.plaintextBytes || size > maxCiphertextBytes) throw rejected()
            check(cancelled)
            // The trusted single-writer contract excludes changes between
            // verified readback and this exclusive same-directory hard link.
            Files.createLink(target, pending)
            if (!Files.isRegularFile(target, NOFOLLOW_LINKS) ||
                !Files.isSameFile(pending, target) || Files.size(target) != size)
                throw rejected()
            // No caller callback after link. Cleanup only the owned stage name.
            Files.delete(pending)
            VaultStoredObject(context, size)
        } finally { active = false }
    }
}
