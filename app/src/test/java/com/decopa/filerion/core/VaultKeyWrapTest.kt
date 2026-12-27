package com.decopa.filerion.core

import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Test

class VaultKeyWrapTest {
    private fun key() = SecretKeySpec(ByteArray(32).also { SecureRandom().nextBytes(it) }, "AES")
    private val context = VaultKeyWrap.Context(UUID.randomUUID(), 1, VaultKeyWrap.Purpose.DEVICE, UUID.randomUUID())

    @Test fun authenticatedRewrapAndRecovery() {
        val device = key()
        val recovery = key()
        val replacement = key()
        val recoveryContext = context.copy(purpose = VaultKeyWrap.Purpose.RECOVERY)
        val original = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val first = VaultKeyWrap.wrap(device, context, original)
        val recovered = VaultKeyWrap.unwrap(device, context, first)
        try {
            assertArrayEquals(original, recovered)
            val backup = VaultKeyWrap.wrap(recovery, recoveryContext, recovered)
            val restored = VaultKeyWrap.unwrap(recovery, recoveryContext, backup)
            try {
                val newEnvelope = VaultKeyWrap.wrap(replacement, context, restored)
                val result = VaultKeyWrap.unwrap(replacement, context, newEnvelope)
                try {
                    assertArrayEquals(original, result)
                } finally { result.fill(0) }
            } finally { restored.fill(0) }
            // Replaying an authentic old envelope is not detected by AEAD alone.
            val replay = VaultKeyWrap.unwrap(device, context, first)
            try { assertArrayEquals(original, replay) } finally { replay.fill(0) }
        } finally { recovered.fill(0); original.fill(0) }
    }

    @Test fun rejectWrongAuthorityMalformedAndTamperedEnvelope() {
        val device = key()
        val original = ByteArray(32)
        val envelope = VaultKeyWrap.wrap(device, context, original)
        fun rejected(action: () -> ByteArray) {
            try {
                val unexpected = action()
                unexpected.fill(0)
                fail("Unapproved key material returned")
            } catch (e: GeneralSecurityException) {
                assertEquals("Vault key wrap rejected", e.message)
            }
        }
        rejected { VaultKeyWrap.unwrap(key(), context, envelope) }
        rejected { VaultKeyWrap.unwrap(device, context.copy(vault = UUID.randomUUID()), envelope) }
        rejected { VaultKeyWrap.unwrap(device, context.copy(generation = 2), envelope) }
        rejected { VaultKeyWrap.unwrap(device, context.copy(binding = UUID.randomUUID()), envelope) }
        rejected { VaultKeyWrap.unwrap(device, context.copy(purpose = VaultKeyWrap.Purpose.RECOVERY), envelope) }
        rejected { VaultKeyWrap.wrap(device, context, ByteArray(31)) }
        rejected { VaultKeyWrap.unwrap(device, context, envelope.copyOf(envelope.size - 1)) }
        rejected { VaultKeyWrap.unwrap(device, context, envelope.copyOf(envelope.size + 1)) }
        for (position in listOf(0, 1, 13, envelope.lastIndex)) {
            val changed = envelope.copyOf()
            changed[position] = (changed[position].toInt() xor 1).toByte()
            rejected { VaultKeyWrap.unwrap(device, context, changed) }
        }
        original.fill(0)
    }
}
