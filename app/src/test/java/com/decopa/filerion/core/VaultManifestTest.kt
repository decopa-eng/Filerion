package com.decopa.filerion.core

import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class VaultManifestTest {
    private fun id() = VaultManifestId(UUID.randomUUID(), 2, 3, UUID.randomUUID())
    private fun entry(id: VaultManifestId, objectId: UUID = UUID.randomUUID(), revision: Long = 1) =
        VaultStoredObject(VaultObjectContext(id.vault, id.generation, objectId, revision, 4),
            StagedCopyEvidence(44, "ab".repeat(32)))
    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected manifest access") }
        catch (e: GeneralSecurityException) { assertEquals("Vault manifest unavailable", e.message); assertNull(e.cause) }
    }

    @Test fun authenticatedCanonicalInventoryAndIndependentIdentity() {
        val id = id()
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        try {
            val a = entry(id, UUID(0, 1))
            val b = entry(id, UUID(0, 2), 2)
            val sealed = VaultManifest.seal(id, key, listOf(b, a))
            assertEquals(listOf(a, b), VaultManifest.open(id, key, sealed))
            assertEquals(emptyList<VaultStoredObject>(), VaultManifest.open(id, key,
                VaultManifest.seal(id, key, emptyList())))
            denied { VaultManifest.open(id.copy(sequence = 4), key, sealed) }
            denied { VaultManifest.open(id.copy(id = UUID.randomUUID()), key, sealed) }
            denied { VaultManifest.open(id.copy(generation = 3), key, sealed) }
            denied { VaultManifest.open(id.copy(vault = UUID.randomUUID()), key, sealed) }
            val wrong = key.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
            try { denied { VaultManifest.open(id, wrong, sealed) } } finally { wrong.fill(0) }
            for (i in listOf(0, 4, 53, sealed.lastIndex)) {
                val bad = sealed.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
                denied { VaultManifest.open(id, key, bad) }
            }
            denied { VaultManifest.open(id, key, sealed + byteArrayOf(0)) }
            denied { VaultManifest.open(id, key, sealed.copyOf(sealed.size - 1)) }
            // Authentic old snapshot is still readable when explicitly selected.
            assertEquals(listOf(a, b), VaultManifest.open(id, key, sealed))
        } finally { key.fill(0) }
    }

    @Test fun rejectsDuplicateCrossVaultAndOversizedInventory() {
        val id = id()
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        try {
            val a = entry(id)
            denied { VaultManifest.seal(id, key, listOf(a, entry(id, a.context.objectId, 2))) }
            denied { VaultManifest.seal(id, key, listOf(entry(id.copy(generation = 1)))) }
            denied { VaultManifest.seal(id, key, listOf(entry(id.copy(vault = UUID.randomUUID())))) }
            denied { VaultManifest.seal(id, key, List(VaultManifest.MAX_ENTRIES + 1) { a }) }
            denied { VaultManifest.open(id, key, ByteArray(VaultManifest.MAX_BYTES + 1)) }
            denied { VaultManifest.seal(id, key.copyOf(31), emptyList()) }
            val full = List(VaultManifest.MAX_ENTRIES) { entry(id, UUID(0, it.toLong())) }
            val sealed = VaultManifest.seal(id, key, full)
            assertEquals(VaultManifest.MAX_BYTES, sealed.size)
            assertEquals(full, VaultManifest.open(id, key, sealed))
        } finally { key.fill(0) }
    }
}
