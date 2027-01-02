package com.decopa.filerion.storage

import android.security.keystore.KeyProperties
import com.decopa.filerion.storage.AndroidVaultDeviceKeyStore.Level
import com.decopa.filerion.storage.AndroidVaultDeviceKeyStore.Placement
import com.decopa.filerion.storage.AndroidVaultDeviceKeyStore.SecurityObservation
import org.junit.Assert.*
import org.junit.Test

class AndroidVaultDeviceKeyStorePolicyTest {
    @Test fun metadataClassificationAndExplicitStrongBoxNeverInferOrDowngrade() {
        val backend = AndroidVaultDeviceKeyStore
        assertEquals(Level.SOFTWARE, backend.classify(KeyProperties.SECURITY_LEVEL_SOFTWARE, true))
        assertEquals(Level.TEE, backend.classify(KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT, null))
        assertEquals(Level.STRONGBOX, backend.classify(KeyProperties.SECURITY_LEVEL_STRONGBOX, null))
        assertEquals(Level.SECURE_UNSPECIFIED, backend.classify(KeyProperties.SECURITY_LEVEL_UNKNOWN_SECURE, null))
        assertEquals(Level.UNKNOWN, backend.classify(Int.MAX_VALUE, true))
        assertEquals(Level.SECURE_UNSPECIFIED, backend.classify(null, true))
        assertEquals(Level.LEGACY_NON_HARDWARE, backend.classify(null, false))
        assertEquals(Level.UNKNOWN, backend.classify(null, null))
        for (level in Level.entries) {
            for (hardwareAuth in listOf(false, true)) {
                val observation = SecurityObservation(level, hardwareAuth)
                assertEquals(level == Level.STRONGBOX && hardwareAuth,
                    backend.acceptsPlacement(Placement.REQUIRE_STRONGBOX, observation))
                assertTrue(backend.acceptsPlacement(Placement.PLATFORM_DEFAULT, observation))
            }
        }
    }
}
