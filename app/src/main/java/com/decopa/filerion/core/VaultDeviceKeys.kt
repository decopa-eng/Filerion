package com.decopa.filerion.core

import java.security.GeneralSecurityException
import java.util.UUID
import javax.crypto.SecretKey

/** A fresh slot permits recovery on a new device without replacing an old key.
 * Persisting/authorizing slots and ensuring freshness are separate contracts. */
internal data class VaultDeviceSlot(val vault: UUID, val generation: Long, val id: UUID) {
    init { require(generation > 0) }
    internal val alias: String get() = "filerion.vault.v1.$vault.$generation.$id"
    internal val context: VaultKeyWrap.Context get() =
        VaultKeyWrap.Context(vault, generation, VaultKeyWrap.Purpose.DEVICE)
}

/** Trusted backend: createUnused must refuse existing entries of any type.
 * Neither lookup nor failure recovery may create, replace or delete a key. */
internal interface VaultDeviceKeyStore {
    fun createUnused(slot: VaultDeviceSlot)
    fun existing(slot: VaultDeviceSlot): SecretKey?
}

/** Unwired lifecycle boundary. A future foreground caller must authorize
 * provisioning explicitly, authenticate, and persist the slot/envelope safely.
 * Authentication, rotation and invocation budgets are not enforced by this class. */
internal class VaultDeviceKeys(private val store: VaultDeviceKeyStore) {
    private fun rejected() = GeneralSecurityException("Vault device key unavailable")
    private inline fun <T> checked(action: () -> T): T = try {
        action()
    } catch (_: GeneralSecurityException) {
        throw rejected()
    } catch (_: RuntimeException) {
        throw rejected()
    }

    fun provision(slot: VaultDeviceSlot) = checked { store.createUnused(slot) }

    fun wrapExisting(slot: VaultDeviceSlot, dataKey: ByteArray): ByteArray = checked {
        val key = store.existing(slot) ?: throw rejected()
        VaultKeyWrap.wrap(key, slot.context, dataKey)
    }

    fun unwrapExisting(slot: VaultDeviceSlot, envelope: ByteArray): ByteArray = checked {
        val key = store.existing(slot) ?: throw rejected()
        VaultKeyWrap.unwrap(key, slot.context, envelope)
    }
}
