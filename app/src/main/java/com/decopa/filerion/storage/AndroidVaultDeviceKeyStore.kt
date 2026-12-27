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
    private const val PROVIDER = "AndroidKeyStore"
    private const val AUTH_SECONDS = 30
    private const val PURPOSES = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT

    private fun store() = KeyStore.getInstance(PROVIDER).apply { load(null) }
    private fun rejected() = GeneralSecurityException("Vault device key unavailable")

    @Synchronized
    @Suppress("DEPRECATION")
    override fun createUnused(slot: VaultDeviceSlot) {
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
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(builder.build())
        validate(slot, generator.generateKey())
    }

    @Synchronized
    override fun existing(slot: VaultDeviceSlot): SecretKey? {
        val ks = store()
        if (!ks.containsAlias(slot.alias)) return null
        val key = ks.getKey(slot.alias, null) as? SecretKey ?: throw rejected()
        validate(slot, key)
        return key
    }

    @Suppress("DEPRECATION")
    private fun validate(slot: VaultDeviceSlot, key: SecretKey) {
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
        // Do not infer hardware-backed security or current authentication
        // from metadata. Actual cipher use and final device tests are required.
    }
}
