package com.decopa.filerion.core

import java.io.IOException
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.UUID

/** One-shot foreground creation ceremony. No plaintext key retained between
 * calls: preparation retains only the recovery handoff and encrypted record.
 * Export the encrypted record to an explicitly fresh target, reveal once,
 * hide/clear the display, and re-enter the code against independent readback.
 * Call close on exit. No persisted current pointer, implicit activation,
 * provider durability, or admitted production cipher/format claim. */
internal class VaultCreation private constructor(
    val binding: VaultSnapshotBinding,
    val recovery: VaultRecoveryId,
    private val handoff: VaultRecoveryHandoff,
    private val record: ByteArray
) : AutoCloseable {
    private enum class State { READY, EXPORTING, EXPORTED, REVEALED, FINISHING, CLOSED }
    private var state = State.READY
    private var exported: VaultRecoveryFiles.Exported? = null

    private fun rejected() = IOException("Vault creation unavailable")
    private inline fun <T> checked(action: () -> T): T = try { action() }
    catch (failure: StagedCopy.Cancelled) { throw failure }
    catch (_: IOException) { throw rejected() }
    catch (_: GeneralSecurityException) { throw rejected() }
    catch (_: RuntimeException) { throw rejected() }

    @Synchronized
    fun exportRecovery(workspace: PrivateCopyStager, operation: UUID, target: NewDocumentTarget,
                       cancelled: () -> Boolean = { false }): NewDocumentReceipt = checked {
        if (state != State.READY) throw rejected()
        state = State.EXPORTING
        try {
            val result = VaultRecoveryFiles.export(handoff,workspace,operation,target,cancelled)
            if (state != State.EXPORTING) throw rejected()
            exported = result
            state = State.EXPORTED
            result.receipt
        } finally { if (state != State.EXPORTED) close() }
    }

    @Synchronized
    fun reveal(): CharArray = checked {
        if (state != State.EXPORTED) throw rejected()
        try {
            val code = handoff.reveal()
            state = State.REVEALED
            code
        } finally { if (state != State.REVEALED) close() }
    }

    /** Every finish attempt consumes the ceremony, even a wrong code.
     * The caller owns/clears the first display before re-entry. Recovery
     * readback is checked by SafeCore before creating any private vault
     * directory or device key. A successful result is an explicit identity
     * pair, not automatic activation. Failure may leave an uncertain record. */
    @Synchronized
    fun finish(entered: CharArray, store: VaultObjectStore, records: VaultDeviceRecordStore,
               cipherFactory: (ByteArray) -> VaultObjectCipher,
               cancelled: () -> Boolean = { false }): VaultSnapshotBinding {
        try {
            return checked {
                if (state != State.REVEALED) throw rejected()
                state = State.FINISHING
                val secret = VaultRecoveryCode.decode(entered) ?: throw rejected()
                try {
                    val confirmation = exported ?: throw rejected()
                    if (!confirmation.confirm(entered,cancelled) || state != State.FINISHING)
                        throw rejected()
                    val key = VaultRecovery.open(recovery,record,secret)
                    try {
                        store.createInitialSnapshot(binding,key,records,cipherFactory) {
                            state != State.FINISHING || cancelled()
                        }
                    } finally { key.fill(0) }
                } finally { secret.fill(0) }
            }
        } finally {
            entered.fill('\u0000')
            close()
        }
    }

    @Synchronized
    override fun close() {
        state = State.CLOSED
        exported = null
        handoff.close()
    }

    override fun toString() = "VaultCreation(redacted)"

    companion object {
        fun prepare(profile: UUID? = null): VaultCreation {
            val vault = UUID.randomUUID()
            val id = VaultManifestId(vault,1,1,UUID.randomUUID())
            val slot = VaultDeviceSlot(vault,1,UUID.randomUUID(),profile)
            val recovery = VaultRecoveryId(vault,1,UUID.randomUUID())
            val key = ByteArray(32)
            try {
                SecureRandom().nextBytes(key)
                val handoff = VaultRecoveryHandoff.create(recovery,key)
                try {
                    return VaultCreation(VaultSnapshotBinding(id,slot),recovery,handoff,handoff.encryptedRecord())
                } catch (failure: RuntimeException) {
                    handoff.close()
                    throw failure
                }
            } finally { key.fill(0) }
        }
    }
}
