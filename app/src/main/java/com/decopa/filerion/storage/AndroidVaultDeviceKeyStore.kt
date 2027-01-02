package com.decopa.filerion.storage

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import com.decopa.filerion.core.VaultDeviceKeyStore
import com.decopa.filerion.core.VaultDeviceSlot
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory

/** Candidate device wrapping backend; not wired into the application.
 * Same-process singleton serializes check/create. The app has no other
 * process or alias writer. No replacement, deletion, export, or fallback.
 * A failed create may leave an entry; never delete it implicitly. */
internal object AndroidVaultDeviceKeyStore : VaultDeviceKeyStore {
    /** Placement is explicit. PLATFORM_DEFAULT asks Android to choose once;
     * it never claims StrongBox or retries a failed StrongBox request. */
    enum class Placement { PLATFORM_DEFAULT, REQUIRE_STRONGBOX }
    enum class Level { SOFTWARE, TEE, STRONGBOX, SECURE_UNSPECIFIED, LEGACY_NON_HARDWARE, UNKNOWN }
    data class SecurityObservation(val level: Level, val authenticationHardwareEnforced: Boolean)

    internal fun classify(reportedLevel: Int?, legacyInsideHardware: Boolean?): Level =
        if (reportedLevel != null) when (reportedLevel) {
            KeyProperties.SECURITY_LEVEL_SOFTWARE -> Level.SOFTWARE
            KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> Level.TEE
            KeyProperties.SECURITY_LEVEL_STRONGBOX -> Level.STRONGBOX
            KeyProperties.SECURITY_LEVEL_UNKNOWN_SECURE -> Level.SECURE_UNSPECIFIED
            else -> Level.UNKNOWN
        } else when (legacyInsideHardware) {
            true -> Level.SECURE_UNSPECIFIED
            false -> Level.LEGACY_NON_HARDWARE
            null -> Level.UNKNOWN
        }

    internal fun acceptsPlacement(placement: Placement, observation: SecurityObservation): Boolean =
        when (placement) {
            Placement.PLATFORM_DEFAULT -> true // observation, not production admission
            Placement.REQUIRE_STRONGBOX -> observation.level == Level.STRONGBOX &&
                observation.authenticationHardwareEnforced
        }

    private const val PROVIDER = "AndroidKeyStore"
    private const val AUTH_SECONDS = 30
    private const val PURPOSES = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT

    private fun store() = KeyStore.getInstance(PROVIDER).apply { load(null) }
    private fun rejected() = GeneralSecurityException("Vault device key unavailable")

    @Synchronized
    override fun createUnused(slot: VaultDeviceSlot) {
        createUnused(slot, Placement.PLATFORM_DEFAULT)
    }

    /** Candidate-only placement selection. StrongBox must be independently
     * observed on API 31+; never silently create a weaker key on failure. */
    @Synchronized
    @Suppress("DEPRECATION")
    fun createUnused(slot: VaultDeviceSlot, placement: Placement): SecurityObservation {
        if (placement == Placement.REQUIRE_STRONGBOX && Build.VERSION.SDK_INT < 31) throw rejected()
        val ks = store()
        if (ks.containsAlias(slot.alias)) throw rejected()
        val builder = KeyGenParameterSpec.Builder(slot.alias, PURPOSES)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(true)
        // This is a bounded OS authorization window, not a per-use prompt.
        if (Build.VERSION.SDK_INT >= 30) {
            builder.setUserAuthenticationParameters(AUTH_SECONDS,
                KeyProperties.AUTH_DEVICE_CREDENTIAL or KeyProperties.AUTH_BIOMETRIC_STRONG)
        } else {
            builder.setUserAuthenticationValidityDurationSeconds(AUTH_SECONDS)
        }
        if (placement == Placement.REQUIRE_STRONGBOX && Build.VERSION.SDK_INT >= 31) {
            builder.setIsStrongBoxBacked(true)
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(builder.build())
        val observation = observe(validate(slot, generator.generateKey()))
        if (!acceptsPlacement(placement, observation)) throw rejected()
        return observation
    }

    @Synchronized
    override fun existing(slot: VaultDeviceSlot): SecretKey? {
        val ks = store()
        if (!ks.containsAlias(slot.alias)) return null
        val key = ks.getKey(slot.alias, null) as? SecretKey ?: throw rejected()
        validate(slot, key)
        return key
    }

    /** Lookup-only observation; no alias creation, key export or current
     * authentication claim. The caller must still enforce its admitted policy. */
    @Synchronized
    fun inspectExisting(slot: VaultDeviceSlot): SecurityObservation? {
        val ks = store()
        if (!ks.containsAlias(slot.alias)) return null
        val key = ks.getKey(slot.alias, null) as? SecretKey ?: throw rejected()
        return observe(validate(slot, key))
    }

    @Suppress("DEPRECATION")
    private fun observe(info: KeyInfo): SecurityObservation = SecurityObservation(
        if (Build.VERSION.SDK_INT >= 31) classify(info.securityLevel, null)
        else classify(null, info.isInsideSecureHardware),
        info.isUserAuthenticationRequirementEnforcedBySecureHardware
    )

    @Suppress("DEPRECATION")
    private fun validate(slot: VaultDeviceSlot, key: SecretKey): KeyInfo {
        if (key.algorithm != KeyProperties.KEY_ALGORITHM_AES) throw rejected()
        val factory = SecretKeyFactory.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        val info = factory.getKeySpec(key, KeyInfo::class.java) as? KeyInfo ?: throw rejected()
        if (info.keystoreAlias != slot.alias ||
            info.origin != KeyProperties.ORIGIN_GENERATED ||
            info.keySize != 256 || info.purposes != PURPOSES ||
            info.blockModes.toSet() != setOf(KeyProperties.BLOCK_MODE_GCM) ||
            info.encryptionPaddings.toSet() != setOf(KeyProperties.ENCRYPTION_PADDING_NONE) ||
            !info.isUserAuthenticationRequired ||
            info.userAuthenticationValidityDurationSeconds != AUTH_SECONDS ||
            info.isUserAuthenticationValidWhileOnBody) throw rejected()
        if (Build.VERSION.SDK_INT >= 30 &&
            info.userAuthenticationType !=
                (KeyProperties.AUTH_DEVICE_CREDENTIAL or KeyProperties.AUTH_BIOMETRIC_STRONG)) throw rejected()
        // KeyInfo is metadata, not current authentication or proof of a
        // successful hardware operation. Actual device tests remain required.
        return info
    }
}
