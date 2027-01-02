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
internal data class VaultStoredObject(val context: VaultObjectContext, val evidence: StagedCopyEvidence) {
    init { require(evidence.bytes > context.plaintextBytes) }
    val ciphertextBytes: Long get() = evidence.bytes
}

/** Explicit identity pair, not a persisted authority or freshness proof. */
internal data class VaultSnapshotBinding(val manifest: VaultManifestId, val slot: VaultDeviceSlot) {
    init { require(manifest.vault == slot.vault && manifest.generation == slot.generation) }
}

/** Authenticated inventory metadata only. Object existence, object AEAD,
 * freshness and full vault integrity have deliberately not been checked. */
internal data class VaultInventory(val binding: VaultSnapshotBinding,
                                   val members: List<VaultStoredObject>,
                                   val plaintextBytes: Long,
                                   val ciphertextBytes: Long)

/** A newly published snapshot and its new member, not a current pointer. */
internal data class VaultAddition(val binding: VaultSnapshotBinding, val member: VaultStoredObject)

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
    private fun admit(bytes: Long, cancelled: () -> Boolean, reservedNames: Int = 2) {
        if (bytes < 0 || bytes > maxStoredBytes / 2 || reservedNames !in 2..maxEntries) throw rejected()
        var remaining = maxStoredBytes - bytes * 2
        var count = 0
        Files.newDirectoryStream(directory).use { entries ->
            for (entry in entries) {
                check(cancelled)
                if (++count > maxEntries - reservedNames) throw rejected()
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
        private var read = false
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
            if (read) throw IOException("Stage already read")
            val input = Files.newInputStream(path, NOFOLLOW_LINKS)
            read = true
            return input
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
            sealLocked(context,maxCiphertextBytes,cipher,openPlaintext,cancelled)
        } finally { active = false }
    }

    private fun sealLocked(context: VaultObjectContext, maxCiphertextBytes: Long,
                           cipher: VaultObjectCipher, openPlaintext: () -> InputStream,
                           cancelled: () -> Boolean): VaultStoredObject {
        check(cancelled)
        initialize()
        val pending = directory.resolve(stem(context) + ".pending")
        val target = directory.resolve(stem(context) + ".object")
        vacant(target)
        vacant(pending)
        admit(maxCiphertextBytes, cancelled)
        val stage = DiskStage(pending)
        val evidence = VaultObjectStreams.sealVerified(context, maxCiphertextBytes, cipher,
            stage, openPlaintext, cancelled)
        if (!Files.isRegularFile(pending, NOFOLLOW_LINKS)) throw rejected()
        val size = Files.size(pending)
        if (size <= context.plaintextBytes || size > maxCiphertextBytes) throw rejected()
        if (evidence.bytes != size) throw rejected()
        check(cancelled)
        // The trusted single-writer contract excludes changes between
        // verified readback and this exclusive same-directory hard link.
        Files.createLink(target, pending)
        if (!Files.isRegularFile(target, NOFOLLOW_LINKS) ||
            !Files.isSameFile(pending, target) || Files.size(target) != size)
            throw rejected()
        // No caller callback after link. Cleanup only the owned stage name.
        Files.delete(pending)
        return VaultStoredObject(context, evidence)
    }

    /** Authenticate the independently selected snapshot before opening any
     * object. Preflight aggregate work bounds, then verify each exact final
     * path with the admitted cipher. Unknown files and pending stages are
     * not members. A failure returns no partial inventory. No pointer update,
     * restore, plaintext export, or freshness guarantee. */
    @Synchronized
    fun verifyManifest(expected: VaultManifestId, dataKey: ByteArray, encoded: ByteArray,
                       cipher: VaultObjectCipher, maxVerifyBytes: Long,
                       cancelled: () -> Boolean = { false }): List<VaultStoredObject> = checked {
        if (active || maxVerifyBytes < 0 || maxVerifyBytes > maxStoredBytes) throw rejected()
        active = true
        try {
            check(cancelled)
            verifyEntries(VaultManifest.open(expected, dataKey, encoded), cipher,
                maxVerifyBytes, cancelled)
        } finally { active = false }
    }

    private fun verifyEntries(entries: List<VaultStoredObject>, cipher: VaultObjectCipher,
                              maxVerifyBytes: Long, cancelled: () -> Boolean): List<VaultStoredObject> {
        if (entries.size > maxEntries || maxVerifyBytes < 0 ||
            maxVerifyBytes > maxStoredBytes) throw rejected()
        var remaining = maxVerifyBytes
        for (entry in entries) {
            check(cancelled)
            if (entry.ciphertextBytes > remaining) throw rejected()
            remaining -= entry.ciphertextBytes
        }
        if (entries.isNotEmpty() && !Files.isDirectory(directory, NOFOLLOW_LINKS))
            throw rejected()
        for (entry in entries) {
            check(cancelled)
            val path = directory.resolve(stem(entry.context) + ".object")
            if (!Files.isRegularFile(path, NOFOLLOW_LINKS) ||
                Files.size(path) != entry.ciphertextBytes) throw rejected()
            VaultObjectStreams.verifyStored(entry, cipher,
                { Files.newInputStream(path, NOFOLLOW_LINKS) }, cancelled)
            if (!Files.isRegularFile(path, NOFOLLOW_LINKS) ||
                Files.size(path) != entry.ciphertextBytes) throw rejected()
        }
        check(cancelled)
        return entries
    }

    private fun manifestStem(id: VaultManifestId) =
        "${id.vault}.${id.generation}.${id.sequence}.${id.id}"

    /** Bounded exact read; never allocate from an untrusted file length. */
    private fun readManifest(path: Path, cancelled: () -> Boolean): ByteArray {
        check(cancelled)
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) throw rejected()
        val size = Files.size(path)
        if (size !in 1L..VaultManifest.MAX_BYTES.toLong()) throw rejected()
        val bytes = ByteArray(size.toInt())
        Files.newInputStream(path, NOFOLLOW_LINKS).use { input ->
            var offset = 0
            while (offset < bytes.size) {
                check(cancelled)
                val n = input.read(bytes, offset, bytes.size - offset)
                if (n <= 0 || n > bytes.size - offset) throw rejected()
                offset += n
            }
            if (input.read() != -1) throw rejected()
        }
        check(cancelled)
        return bytes
    }

    /** Publish an explicitly authorized snapshot with a fresh ID, in the
     * same owner/lock/quota as objects. Reserve the pending name before
     * sealing so a failed seal cannot be retried under that identity.
     * Reopen exact ciphertext, authenticate and verify all members before
     * exclusive link. Never replace old snapshots or select a latest one.
     * No directory fsync, rollback protection or source-removal authority. */
    @Synchronized
    fun publishManifest(id: VaultManifestId, dataKey: ByteArray,
                        entries: List<VaultStoredObject>, cipher: VaultObjectCipher,
                        maxVerifyBytes: Long, cancelled: () -> Boolean = { false }): VaultManifestId = checked {
        if (active || dataKey.size != 32 || entries.size > VaultManifest.MAX_ENTRIES ||
            entries.size > maxEntries || maxVerifyBytes < 0 ||
            maxVerifyBytes > maxStoredBytes) throw rejected()
        active = true
        val ownedKey = dataKey.copyOf()
        try {
            publishManifestLocked(id,ownedKey,entries,cipher,maxVerifyBytes,cancelled)
        } finally {
            ownedKey.fill(0)
            active = false
        }
    }

    private fun publishManifestLocked(id: VaultManifestId, dataKey: ByteArray,
                                      entries: List<VaultStoredObject>, cipher: VaultObjectCipher,
                                      maxVerifyBytes: Long, cancelled: () -> Boolean): VaultManifestId {
        check(cancelled)
        val snapshot = entries.toList()
        if (snapshot.size > VaultManifest.MAX_ENTRIES || snapshot.size > maxEntries)
            throw rejected()
        var remaining = maxVerifyBytes
        val identities = HashSet<java.util.UUID>()
        for (entry in snapshot) {
            check(cancelled)
            if (entry.context.vault != id.vault || entry.context.generation != id.generation ||
                !identities.add(entry.context.objectId) || entry.ciphertextBytes > remaining)
                throw rejected()
            remaining -= entry.ciphertextBytes
        }
        initialize()
        val stem = manifestStem(id)
        val pending = directory.resolve(stem + ".manifest.pending")
        val target = directory.resolve(stem + ".manifest")
        vacant(pending)
        vacant(target)
        // Exact v1 encoded size (including header, IV, count and tag).
        // Obtain it from the codec to avoid duplicating wire constants.
        val size = VaultManifest.encodedSize(snapshot.size)
        admit(size.toLong(), cancelled)
        val encoded = FileChannel.open(pending, CREATE_NEW, WRITE, NOFOLLOW_LINKS).use { channel ->
            val bytes = VaultManifest.seal(id, dataKey, snapshot)
            if (bytes.size != size) throw rejected()
            val buffer = java.nio.ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) {
                check(cancelled)
                if (channel.write(buffer) <= 0) throw rejected()
            }
            channel.force(true)
            bytes
        }
        val observed = readManifest(pending, cancelled)
        if (!observed.contentEquals(encoded)) throw rejected()
        val verified = verifyEntries(VaultManifest.open(id, dataKey, observed),
            cipher, maxVerifyBytes, cancelled)
        if (verified != snapshot.sortedBy { it.context.objectId }) throw rejected()
        check(cancelled)
        Files.createLink(target, pending)
        if (!Files.isRegularFile(target, NOFOLLOW_LINKS) ||
            !Files.isSameFile(target, pending) || Files.size(target) != size.toLong())
            throw rejected()
        Files.delete(pending)
        return id
    }

    /** Open only the explicitly expected final manifest name. Pending and
     * unrelated snapshots cannot be selected implicitly; authentic historical
     * snapshots remain readable. Full object verification, no plaintext output. */
    @Synchronized
    fun openManifest(expected: VaultManifestId, dataKey: ByteArray, cipher: VaultObjectCipher,
                     maxVerifyBytes: Long, cancelled: () -> Boolean = { false }): List<VaultStoredObject> = checked {
        if (active || maxVerifyBytes < 0 || maxVerifyBytes > maxStoredBytes) throw rejected()
        active = true
        try {
            check(cancelled)
            if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw rejected()
            val encoded = readManifest(directory.resolve(manifestStem(expected) + ".manifest"), cancelled)
            verifyEntries(VaultManifest.open(expected, dataKey, encoded), cipher,
                maxVerifyBytes, cancelled)
        } finally { active = false }
    }

    /** Export one explicitly selected, fully verified historical snapshot.
     * Re-entered recovery code must authenticate the supplied encrypted
     * recovery record and recover the same data key. Only ciphertext goes
     * through SafeCore staging and the explicitly fresh target. No source
     * mutation, retry, deletion, latest-state or durable backup claim. */
    @Synchronized
    fun exportBackup(expected: VaultManifestId, dataKey: ByteArray,
                     recoveryId: VaultRecoveryId, recoveryRecord: ByteArray, entered: CharArray,
                     cipher: VaultObjectCipher, maxBackupBytes: Long,
                     workspace: PrivateCopyStager, operationId: java.util.UUID,
                     target: NewDocumentTarget, cancelled: () -> Boolean = { false }): NewDocumentReceipt {
        try {
            return checked {
                if (active || dataKey.size != 32 || recoveryRecord.size != VaultRecovery.RECORD_BYTES ||
                    recoveryId.vault != expected.vault || recoveryId.generation != expected.generation ||
                    maxBackupBytes < 0) throw rejected()
                val ownedKey = dataKey.copyOf()
                active = true
                try {
                    check(cancelled)
                    val record = recoveryRecord.copyOf()
                    val secret = VaultRecoveryCode.decode(entered) ?: throw rejected()
                    try {
                        val recovered = VaultRecovery.open(recoveryId, record, secret)
                        try {
                            if (!java.security.MessageDigest.isEqual(ownedKey, recovered)) throw rejected()
                        } finally { recovered.fill(0) }
                    } finally {
                        secret.fill(0)
                        entered.fill('\u0000')
                    }
                    if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw rejected()
                    val manifest = readManifest(directory.resolve(manifestStem(expected) + ".manifest"), cancelled)
                    val prefix = VaultBackup.prefix(record, manifest)
                    if (prefix.size.toLong() > maxBackupBytes) throw rejected()
                    val budget = minOf(maxStoredBytes, maxBackupBytes - prefix.size)
                    val entries = verifyEntries(VaultManifest.open(expected, ownedKey, manifest),
                        cipher, budget, cancelled)
                    var total = prefix.size.toLong()
                    for (entry in entries) {
                        if (entry.ciphertextBytes > maxBackupBytes - total) throw rejected()
                        total += entry.ciphertextBytes
                    }
                    check(cancelled)
                    val staged = workspace.stage(operationId, {
                        VaultBackup.Source(prefix, entries, { entry ->
                            val path = directory.resolve(stem(entry.context) + ".object")
                            if (!Files.isRegularFile(path, NOFOLLOW_LINKS) ||
                                Files.size(path) != entry.ciphertextBytes) throw rejected()
                            Files.newInputStream(path, NOFOLLOW_LINKS)
                        }, cancelled)
                    }, total, total, cancelled)
                    check(cancelled)
                    workspace.exportNewDocument(staged, target, cancelled)
                } finally {
                    ownedKey.fill(0)
                    active = false
                }
            }
        } finally { entered.fill('\u0000') }
    }

    private fun readBackupExact(input: InputStream, size: Int, cancelled: () -> Boolean): ByteArray {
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

    /** Restore only into a newly created, independent private directory.
     * Expected identities come from explicit approval, not the archive.
     * Authenticate recovery and inventory before any filesystem write.
     * Copy ciphertext only, verify every staged object with the recovered
     * key, require complete archive EOF and successful source close before
     * linking any final names. Manifest last; no activation/device key
     * provisioning, source deletion, automatic retry or freshness claim.
     * On failure preserve the new directory for explicit reconciliation. */
    @Synchronized
    fun restoreBackup(expected: VaultManifestId, recoveryId: VaultRecoveryId,
                      entered: CharArray, maxBackupBytes: Long,
                      cipherFactory: (ByteArray) -> VaultObjectCipher,
                      openBackup: () -> InputStream,
                      cancelled: () -> Boolean = { false }): List<VaultStoredObject> {
        try {
            return checked {
                if (active || recoveryId.vault != expected.vault ||
                    recoveryId.generation != expected.generation ||
                    maxBackupBytes < VaultBackup.HEADER_BYTES.toLong() +
                        VaultRecovery.RECORD_BYTES + VaultManifest.encodedSize(0)) throw rejected()
                active = true
                try {
                    check(cancelled)
                    vacant(directory)
                    val restored = openBackup().use { input ->
                        val header = java.nio.ByteBuffer.wrap(
                            readBackupExact(input, VaultBackup.HEADER_BYTES, cancelled))
                        if (header.int != VaultBackup.MAGIC || header.get() != VaultBackup.VERSION)
                            throw rejected()
                        val manifestSize = header.int
                        if (manifestSize !in VaultManifest.encodedSize(0)..VaultManifest.MAX_BYTES)
                            throw rejected()
                        val prefixSize = VaultBackup.HEADER_BYTES.toLong() +
                            VaultRecovery.RECORD_BYTES + manifestSize
                        if (prefixSize > maxBackupBytes || manifestSize.toLong() > maxStoredBytes / 2)
                            throw rejected()
                        val record = readBackupExact(input, VaultRecovery.RECORD_BYTES, cancelled)
                        val manifest = readBackupExact(input, manifestSize, cancelled)
                        val secret = VaultRecoveryCode.decode(entered) ?: throw rejected()
                        val key = try { VaultRecovery.open(recoveryId, record, secret) }
                        finally { secret.fill(0); entered.fill('\u0000') }
                        try {
                            val entries = VaultManifest.open(expected, key, manifest)
                            // Conservative two-name/two-size headroom for every
                            // member and the final manifest, including uncertainty.
                            if (entries.size + 1 > maxEntries / 2) throw rejected()
                            var archiveRemaining = maxBackupBytes - prefixSize
                            var storageRemaining = maxStoredBytes / 2 - manifestSize
                            for (entry in entries) {
                                check(cancelled)
                                if (entry.ciphertextBytes > archiveRemaining ||
                                    entry.ciphertextBytes > storageRemaining) throw rejected()
                                archiveRemaining -= entry.ciphertextBytes
                                storageRemaining -= entry.ciphertextBytes
                            }
                            val cipher = cipherFactory(key)
                            check(cancelled)
                            // Atomic fresh directory creation, not initialize():
                            // an existing directory is never an eligible target.
                            Files.createDirectory(directory)
                            if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw rejected()
                            val buffer = ByteArray(64 * 1024)
                            try {
                                for (entry in entries) {
                                    check(cancelled)
                                    val pending = directory.resolve(stem(entry.context) + ".pending")
                                    FileChannel.open(pending, CREATE_NEW, WRITE, NOFOLLOW_LINKS).use { channel ->
                                        var remaining = entry.ciphertextBytes
                                        while (remaining > 0) {
                                            check(cancelled)
                                            val request = minOf(remaining, buffer.size.toLong()).toInt()
                                            val n = input.read(buffer, 0, request)
                                            check(cancelled)
                                            if (n <= 0 || n > request) throw rejected()
                                            val chunk = java.nio.ByteBuffer.wrap(buffer, 0, n)
                                            while (chunk.hasRemaining()) {
                                                check(cancelled)
                                                if (channel.write(chunk) <= 0) throw rejected()
                                            }
                                            remaining -= n
                                        }
                                        channel.force(true)
                                    }
                                    if (!Files.isRegularFile(pending, NOFOLLOW_LINKS) ||
                                        Files.size(pending) != entry.ciphertextBytes) throw rejected()
                                    VaultObjectStreams.verifyStored(entry, cipher,
                                        { Files.newInputStream(pending, NOFOLLOW_LINKS) }, cancelled)
                                }
                            } finally { buffer.fill(0) }
                            check(cancelled)
                            if (input.read() != -1) throw rejected()
                            check(cancelled)
                            entries to manifest
                        } finally { key.fill(0) }
                    }
                    // Source close has succeeded. All payloads are authenticated.
                    // Persist the exact authenticated manifest, not a re-seal
                    // under the historical identity.
                    val (entries, manifest) = restored
                    val pendingManifest = directory.resolve(manifestStem(expected) + ".manifest.pending")
                    val finalManifest = directory.resolve(manifestStem(expected) + ".manifest")
                    check(cancelled)
                    FileChannel.open(pendingManifest, CREATE_NEW, WRITE, NOFOLLOW_LINKS).use { channel ->
                        val bytes = java.nio.ByteBuffer.wrap(manifest)
                        while (bytes.hasRemaining()) {
                            check(cancelled)
                            if (channel.write(bytes) <= 0) throw rejected()
                        }
                        channel.force(true)
                    }
                    if (!readManifest(pendingManifest, cancelled).contentEquals(manifest)) throw rejected()
                    for (entry in entries) {
                        check(cancelled)
                        val pending = directory.resolve(stem(entry.context) + ".pending")
                        val target = directory.resolve(stem(entry.context) + ".object")
                        linkRestored(pending, target, entry.ciphertextBytes)
                    }
                    check(cancelled)
                    // Last effect: only this exact manifest can authorize the
                    // restored membership. No callbacks between link and return.
                    linkRestored(pendingManifest, finalManifest, manifest.size.toLong())
                    entries
                } finally { active = false }
            }
        } finally { entered.fill('\u0000') }
    }

    private fun linkRestored(pending: Path, target: Path, size: Long) {
        if (!Files.isRegularFile(pending, NOFOLLOW_LINKS) || Files.size(pending) != size)
            throw rejected()
        Files.createLink(target, pending)
        if (!Files.isRegularFile(target, NOFOLLOW_LINKS) ||
            !Files.isSameFile(target, pending) || Files.size(target) != size) throw rejected()
        Files.delete(pending)
    }

    /** Full recovered snapshot verification before any device key creation.
     * The trusted caller independently approves both identities and owns
     * the private directories. No implicit latest pointer or UI activation. */
    @Synchronized
    fun bindRecoveredSnapshot(expected: VaultManifestId, recoveryId: VaultRecoveryId,
                              recoveryRecord: ByteArray, entered: CharArray,
                              destination: VaultDeviceSlot, records: VaultDeviceRecordStore,
                              cipherFactory: (ByteArray) -> VaultObjectCipher,
                              maxVerifyBytes: Long,
                              cancelled: () -> Boolean = { false }): VaultSnapshotBinding {
        try {
            return checked {
                if (active || recoveryId.vault != expected.vault ||
                    recoveryId.generation != expected.generation ||
                    destination.vault != expected.vault ||
                    destination.generation != expected.generation ||
                    recoveryRecord.size != VaultRecovery.RECORD_BYTES ||
                    maxVerifyBytes < 0 || maxVerifyBytes > maxStoredBytes) throw rejected()
                active = true
                try {
                    check(cancelled)
                    val secret = VaultRecoveryCode.decode(entered) ?: throw rejected()
                    val key = try { VaultRecovery.open(recoveryId, recoveryRecord.copyOf(), secret) }
                    finally { secret.fill(0); entered.fill('\u0000') }
                    try {
                        verifySnapshotWithKey(expected, key, cipherFactory, maxVerifyBytes, cancelled)
                        check(cancelled)
                        records.provision(destination,key,cancelled)
                        check(cancelled)
                        VaultSnapshotBinding(expected, destination)
                    } finally { key.fill(0) }
                } finally { active = false }
            }
        } finally { entered.fill('\u0000') }
    }

    /** Reauthenticate both device record and every member of the independently
     * selected snapshot. No plaintext or key returned, no cached authority. */
    @Synchronized
    fun openBoundSnapshot(binding: VaultSnapshotBinding, records: VaultDeviceRecordStore,
                          cipherFactory: (ByteArray) -> VaultObjectCipher,
                          maxVerifyBytes: Long,
                          cancelled: () -> Boolean = { false }): List<VaultStoredObject> = checked {
        if (active || maxVerifyBytes < 0 || maxVerifyBytes > maxStoredBytes) throw rejected()
        active = true
        try {
            check(cancelled)
            val key = records.open(binding.slot,cancelled)
            try {
                verifySnapshotWithKey(binding.manifest, key, cipherFactory, maxVerifyBytes, cancelled)
            } finally { key.fill(0) }
        } finally { active = false }
    }

    private fun verifySnapshotWithKey(expected: VaultManifestId, key: ByteArray,
                                     cipherFactory: (ByteArray) -> VaultObjectCipher,
                                     maxVerifyBytes: Long, cancelled: () -> Boolean): List<VaultStoredObject> {
        check(cancelled)
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw rejected()
        val encoded = readManifest(directory.resolve(manifestStem(expected) + ".manifest"), cancelled)
        val entries = VaultManifest.open(expected, key, encoded)
        return verifyEntries(entries, cipherFactory(key), maxVerifyBytes, cancelled)
    }

    /** Low-cost foreground listing for an independently approved binding.
     * Authenticate the device record and exact selected encrypted manifest,
     * without constructing a content cipher, enumerating the directory or
     * opening any object. A missing or corrupt member is NOT a successful
     * integrity check: consumers must use the separate verified read/open
     * operations. Return no plaintext content, key or filesystem path. */
    @Synchronized
    fun readBoundInventory(binding: VaultSnapshotBinding, records: VaultDeviceRecordStore,
                           cancelled: () -> Boolean = { false }): VaultInventory = checked {
        if (active) throw rejected()
        active = true
        try {
            check(cancelled)
            val key = records.open(binding.slot,cancelled)
            try {
                check(cancelled)
                if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw rejected()
                val entries = VaultManifest.open(binding.manifest,key,
                    readManifest(directory.resolve(manifestStem(binding.manifest)+".manifest"),cancelled))
                if (entries.size > maxEntries) throw rejected()
                var remaining = maxStoredBytes
                var plaintext = 0L
                for (entry in entries) {
                    check(cancelled)
                    if (entry.ciphertextBytes > remaining) throw rejected()
                    remaining -= entry.ciphertextBytes
                    // Each plaintext length is smaller than its ciphertext.
                    // The aggregate ciphertext budget bounds both sums.
                    plaintext += entry.context.plaintextBytes
                }
                check(cancelled)
                VaultInventory(binding,entries.toList(),plaintext,maxStoredBytes-remaining)
            } finally { key.fill(0) }
        } finally { active = false }
    }

    /** Explicit foreground small-object read from an independently approved
     * binding and exact receipt. Reauthenticate the device record and manifest,
     * require exact membership, then authenticate just the selected object.
     * Not a whole-vault integrity claim. No plaintext file, session or export.
     * Caller owns and must clear the returned array. */
    @Synchronized
    fun readBoundObject(binding: VaultSnapshotBinding, expected: VaultStoredObject,
                        records: VaultDeviceRecordStore,
                        cipherFactory: (ByteArray) -> VaultObjectCipher,
                        maxPlaintextBytes: Int,
                        cancelled: () -> Boolean = { false }): ByteArray = checked {
        if (active || expected.context.vault != binding.manifest.vault ||
            expected.context.generation != binding.manifest.generation ||
            maxPlaintextBytes !in 0..VaultObjectStreams.MAX_PREVIEW_BYTES ||
            expected.context.plaintextBytes > maxPlaintextBytes ||
            expected.ciphertextBytes > VaultObjectStreams.MAX_PREVIEW_CIPHERTEXT_BYTES ||
            expected.ciphertextBytes > maxStoredBytes) throw rejected()
        active = true
        try {
            check(cancelled)
            val key = records.open(binding.slot,cancelled)
            try {
                check(cancelled)
                if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw rejected()
                val encoded = readManifest(directory.resolve(manifestStem(binding.manifest) + ".manifest"), cancelled)
                val entries = VaultManifest.open(binding.manifest, key, encoded)
                if (entries.size > maxEntries || expected !in entries) throw rejected()
                val path = directory.resolve(stem(expected.context) + ".object")
                if (!Files.isRegularFile(path, NOFOLLOW_LINKS) ||
                    Files.size(path) != expected.ciphertextBytes) throw rejected()
                check(cancelled)
                val plain = VaultObjectStreams.readSmallStored(expected, cipherFactory(key),
                    maxPlaintextBytes, { Files.newInputStream(path, NOFOLLOW_LINKS) }, cancelled)
                var transferred = false
                try {
                    check(cancelled)
                    if (!Files.isRegularFile(path, NOFOLLOW_LINKS) ||
                        Files.size(path) != expected.ciphertextBytes) throw rejected()
                    transferred = true
                    plain
                } finally { if (!transferred) plain.fill(0) }
            } finally { key.fill(0) }
        } finally { active = false }
    }

    /** First snapshot only; the creation ceremony must have authenticated
     * the independently read recovery record before calling this method.
     * No existing directory is eligible. Empty snapshot is published before
     * provisioning a fresh device slot. No implicit current pointer, retry,
     * deletion or rollback of uncertain effects. */
    @Synchronized
    internal fun createInitialSnapshot(binding: VaultSnapshotBinding, dataKey: ByteArray,
                                       records: VaultDeviceRecordStore,
                                       cipherFactory: (ByteArray) -> VaultObjectCipher,
                                       cancelled: () -> Boolean): VaultSnapshotBinding = checked {
        val id = binding.manifest
        if (active || id.generation != 1L || id.sequence != 1L ||
            dataKey.size != 32 || VaultManifest.encodedSize(0).toLong() > maxStoredBytes / 2)
            throw rejected()
        active = true
        val key = dataKey.copyOf()
        try {
            check(cancelled)
            vacant(directory)
            // Require the selected provider to be constructible even though
            // the empty manifest has no object ciphertext to authenticate.
            cipherFactory(key)
            check(cancelled)
            Files.createDirectory(directory)
            if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw rejected()
            val pending = directory.resolve(manifestStem(id) + ".manifest.pending")
            val target = directory.resolve(manifestStem(id) + ".manifest")
            val encoded = FileChannel.open(pending, CREATE_NEW, WRITE, NOFOLLOW_LINKS).use { channel ->
                val bytes = VaultManifest.seal(id,key,emptyList())
                val buffer = java.nio.ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) {
                    check(cancelled)
                    if (channel.write(buffer) <= 0) throw rejected()
                }
                channel.force(true)
                bytes
            }
            val observed = readManifest(pending,cancelled)
            if (!observed.contentEquals(encoded) || VaultManifest.open(id,key,observed).isNotEmpty())
                throw rejected()
            check(cancelled)
            linkRestored(pending,target,encoded.size.toLong())
            check(cancelled)
            records.provision(binding.slot,key,cancelled)
            check(cancelled)
            binding
        } finally {
            key.fill(0)
            active = false
        }
    }

    /** Add one new object to an explicitly selected authenticated snapshot.
     * Old snapshots remain immutable. Caller chooses fresh IDs; a failed
     * operation can leave an orphan ciphertext or pending record, never
     * authorization to delete the source or retry the same identity.
     * Hold the owner guard across both writes and all callbacks. */
    @Synchronized
    fun addBoundObject(binding: VaultSnapshotBinding, next: VaultManifestId,
                       context: VaultObjectContext, records: VaultDeviceRecordStore,
                       cipherFactory: (ByteArray) -> VaultObjectCipher,
                       maxCiphertextBytes: Long, maxVerifyBytes: Long,
                       openPlaintext: () -> InputStream,
                       cancelled: () -> Boolean = { false }): VaultAddition = checked {
        val old = binding.manifest
        if (active || old.sequence == Long.MAX_VALUE || next.sequence != old.sequence + 1 ||
            next.vault != old.vault || next.generation != old.generation || next.id == old.id ||
            context.vault != old.vault || context.generation != old.generation ||
            context.revision != 1L || maxCiphertextBytes <= context.plaintextBytes ||
            maxCiphertextBytes > maxStoredBytes / 2 || maxVerifyBytes < 0 ||
            maxVerifyBytes > maxStoredBytes) throw rejected()
        active = true
        try {
            check(cancelled)
            val key = records.open(binding.slot,cancelled)
            try {
                if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw rejected()
                val prior = VaultManifest.open(old,key,
                    readManifest(directory.resolve(manifestStem(old)+".manifest"),cancelled))
                if (prior.size >= VaultManifest.MAX_ENTRIES || prior.size >= maxEntries ||
                    prior.any { it.context.objectId == context.objectId }) throw rejected()
                var remaining = maxVerifyBytes
                for (entry in prior) {
                    check(cancelled)
                    if (entry.ciphertextBytes > remaining) throw rejected()
                    remaining -= entry.ciphertextBytes
                    val path = directory.resolve(stem(entry.context)+".object")
                    if (!Files.isRegularFile(path, NOFOLLOW_LINKS) ||
                        Files.size(path) != entry.ciphertextBytes) throw rejected()
                }
                if (maxCiphertextBytes > remaining) throw rejected()
                val manifestBytes = VaultManifest.encodedSize(prior.size+1).toLong()
                if (manifestBytes > maxStoredBytes / 2 - maxCiphertextBytes) throw rejected()
                val nextStem = manifestStem(next)
                vacant(directory.resolve(nextStem+".manifest"))
                vacant(directory.resolve(nextStem+".manifest.pending"))
                vacant(directory.resolve(stem(context)+".object"))
                vacant(directory.resolve(stem(context)+".pending"))
                // Conservative simultaneous headroom for both stages and links.
                admit(maxCiphertextBytes+manifestBytes,cancelled,4)
                val cipher = cipherFactory(key)
                val member = sealLocked(context,maxCiphertextBytes,cipher,openPlaintext,cancelled)
                // Full final authentication of all members once, after the
                // object write. Corrupt old content leaves an orphan object,
                // but never an accepted new snapshot. No prior full scan.
                publishManifestLocked(next,key,prior+member,cipher,maxVerifyBytes,cancelled)
                VaultAddition(VaultSnapshotBinding(next,binding.slot),member)
            } finally { key.fill(0) }
        } finally { active = false }
    }
}
