package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.security.GeneralSecurityException
import java.util.UUID

/** Recovery-file integration over existing SafeCore, worker-only. All provider
 * operations are through trusted adapters selected by the user. Only encrypted
 * recovery records leave the private workspace, never the recovery code.
 * No automatic retry, overwrite, delete or backup/freshness assertion. */
internal object VaultRecoveryFiles {
    private fun rejected() = IOException("Vault recovery file unavailable")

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

    /** Own exactly one opened stream. Read at most RECORD_BYTES + 1 bytes,
     * reject non-progress, trailing data and close failure. */
    private fun readExact(open: () -> InputStream, cancelled: () -> Boolean): ByteArray {
        check(cancelled)
        val buffer = ByteArray(VaultRecovery.RECORD_BYTES + 1)
        var count = 0
        open().use { input ->
            while (count < buffer.size) {
                check(cancelled)
                val n = input.read(buffer, count, buffer.size - count)
                check(cancelled)
                if (n == -1) break
                if (n <= 0 || n > buffer.size - count) throw rejected()
                count += n
            }
        }
        check(cancelled)
        if (count != VaultRecovery.RECORD_BYTES) throw rejected()
        return buffer.copyOf(count)
    }

    internal class Exported internal constructor(
        val receipt: NewDocumentReceipt,
        private val handoff: VaultRecoveryHandoff,
        private val target: NewDocumentTarget
    ) {
        /** Reopen the same exact target, rather than confirm a cached record.
         * A successful confirmation is observed readback, not durable backup. */
        fun confirm(entered: CharArray, cancelled: () -> Boolean = { false }): Boolean {
            try {
                return checked {
                    check(cancelled)
                    if (handoff.state != VaultRecoveryHandoff.State.REVEALED) return@checked false
                    if (target.fingerprint != receipt.targetSha256) throw rejected()
                    target.checkAfter(receipt.evidence.bytes)
                    val observed = readExact({ target.openRead() }, cancelled)
                    target.checkAfter(receipt.evidence.bytes)
                    if (target.fingerprint != receipt.targetSha256) throw rejected()
                    check(cancelled)
                    handoff.confirm(observed, entered)
                }
            } finally { entered.fill('\u0000') }
        }
    }

    fun export(handoff: VaultRecoveryHandoff, workspace: PrivateCopyStager,
               operationId: UUID, target: NewDocumentTarget,
               cancelled: () -> Boolean = { false }): Exported = checked {
        check(cancelled)
        val record = handoff.encryptedRecord()
        val size = VaultRecovery.RECORD_BYTES.toLong()
        if (record.size.toLong() != size) throw rejected()
        val staged = workspace.stage(operationId, { ByteArrayInputStream(record) },
            size, size, cancelled)
        check(cancelled)
        val receipt = workspace.exportNewDocument(staged, target, cancelled)
        check(cancelled)
        Exported(receipt, handoff, target)
    }

    /** Own the exact immutable ciphertext snapshot selected for preview.
     * No device key is created by reading or inspecting an imported file.
     * Identity is untrusted until the code authenticates the entire record. */
    internal class Imported internal constructor(
        val identity: VaultRecoveryId, private val encoded: ByteArray
    ) {
        /** Caller must explicitly approve the previewed identity and a fresh
         * matching destination. No implicit publication or replacement. */
        fun restore(approved: VaultRecoveryId, entered: CharArray, destination: VaultDeviceSlot,
                    keys: VaultDeviceKeys): VaultDeviceRecord {
            try {
                return checked {
                    if (approved != identity) throw rejected()
                    val secret = VaultRecoveryCode.decode(entered) ?: throw rejected()
                    try { VaultRecovery.restoreToDevice(approved, encoded, secret, destination, keys) }
                    finally { secret.fill(0) }
                }
            } finally { entered.fill('\u0000') }
        }
    }

    fun readImport(open: () -> InputStream,
                   cancelled: () -> Boolean = { false }): Imported = checked {
        val encoded = readExact(open, cancelled)
        Imported(VaultRecovery.inspect(encoded), encoded)
    }
}
