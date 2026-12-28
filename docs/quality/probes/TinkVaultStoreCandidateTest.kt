package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.security.SecureRandom
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Isolated real Tink + actual private store + encrypted inventory + recovery.
 * Synthetic data only; no real Android Keystore, portable backup or UI. */
class TinkVaultStoreCandidateTest {
    @get:Rule val temp = TemporaryFolder()
    private fun key() = ByteArray(32).also { SecureRandom().nextBytes(it) }
    private fun objectPath(root: Path, ctx: VaultObjectContext) =
        root.resolve("${ctx.vault}.${ctx.generation}.${ctx.objectId}.${ctx.revision}.object")
    private fun manifestPath(root: Path, id: VaultManifestId) =
        root.resolve("${id.vault}.${id.generation}.${id.sequence}.${id.id}.manifest")
    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected vault access") }
        catch (e: IOException) { assertEquals("Vault object store unavailable", e.message); assertNull(e.cause) }
    }

    @Test fun recoveredKeyReopensActualPublishedObjectsAndSnapshots() {
        val root = temp.root.toPath().resolve("private-vault")
        val dataKey = key()
        val vault = UUID.randomUUID()
        val recovery = VaultRecoveryId(vault, 1, UUID.randomUUID())
        val id = VaultManifestId(vault, 1, 1, UUID.randomUUID())
        val next = id.copy(sequence = 2, id = UUID.randomUUID())
        val ctx = VaultObjectContext(vault, 1, UUID.randomUUID(), 1, 131073)
        val empty = VaultObjectContext(vault, 1, UUID.randomUUID(), 1, 0)
        val store = VaultObjectStore(root, 4L*1024*1024, 32)
        try {
            VaultRecovery.create(recovery, dataKey).use { material ->
                val record = material.record()
                val secret = material.takeSecret()
                try {
                    val cipher = TinkVaultObjectCipherCandidate.fromDataKey(dataKey)
                    val a = store.seal(ctx, ctx.plaintextBytes+8192, cipher,
                        { ByteArrayInputStream(ByteArray(ctx.plaintextBytes.toInt()) { (it xor (it ushr 8)).toByte() }) })
                    val b = store.seal(empty, 8192, cipher, { ByteArrayInputStream(ByteArray(0)) })
                    val total = a.ciphertextBytes+b.ciphertextBytes
                    assertEquals(id, store.publishManifest(id, dataKey, listOf(a,b), cipher,total))
                    val original = Files.readAllBytes(manifestPath(root,id))
                    assertEquals(next, store.publishManifest(next,dataKey,listOf(b),cipher,b.ciphertextBytes))
                    denied { store.publishManifest(id,dataKey,listOf(b),cipher,b.ciphertextBytes) }
                    assertArrayEquals(original, Files.readAllBytes(manifestPath(root,id)))
                    // Simulate loss of the original key bytes. No old device record or
                    // cipher is passed to the reopened store.
                    dataKey.fill(0)
                    val restored = VaultRecovery.open(recovery,record,secret)
                    try {
                        val independent = TinkVaultObjectCipherCandidate.fromDataKey(restored)
                        val reopened = VaultObjectStore(root,4L*1024*1024,32)
                        assertEquals(setOf(a,b), reopened.openManifest(id,restored,independent,total).toSet())
                        assertEquals(listOf(b), reopened.openManifest(next,restored,independent,b.ciphertextBytes))
                        assertFalse(Files.exists(root.resolve("${id.vault}.${id.generation}.${id.sequence}.${id.id}.manifest.pending")))
                        val digest = java.security.MessageDigest.getInstance("SHA-256")
                            .digest(Files.readAllBytes(objectPath(root,ctx)))
                            .joinToString("") { "%02x".format(it.toInt() and 255) }
                        assertEquals(a.evidence.sha256,digest)
                    } finally { restored.fill(0) }
                } finally { secret.fill(0) }
            }
        } finally { dataKey.fill(0) }
    }

    @Test fun validCiphertextFromAnotherObjectCannotSubstituteOrPublish() {
        val root = temp.root.toPath().resolve("substitution")
        val dataKey = key()
        val vault = UUID.randomUUID()
        val id = VaultManifestId(vault,1,1,UUID.randomUUID())
        val ctx = VaultObjectContext(vault,1,UUID.randomUUID(),1,8193)
        val other = ctx.copy(objectId=UUID.randomUUID())
        val store = VaultObjectStore(root,1024L*1024,32)
        try {
            val cipher = TinkVaultObjectCipherCandidate.fromDataKey(dataKey)
            val a = store.seal(ctx,16384,cipher,{ ByteArrayInputStream(ByteArray(8193){1}) })
            val b = store.seal(other,16384,cipher,{ ByteArrayInputStream(ByteArray(8193){2}) })
            assertEquals(a.ciphertextBytes,b.ciphertextBytes)
            store.publishManifest(id,dataKey,listOf(a),cipher,a.ciphertextBytes)
            val target = objectPath(root,ctx)
            val original = Files.readAllBytes(target)
            Files.write(target,Files.readAllBytes(objectPath(root,other)))
            denied { store.openManifest(id,dataKey,cipher,a.ciphertextBytes) }
            // Even an authenticated manifest with the substituted digest cannot
            // authenticate ciphertext under the independently expected object AAD.
            val forgedReceipt = VaultStoredObject(ctx,b.evidence)
            val next = id.copy(sequence=2,id=UUID.randomUUID())
            denied { store.publishManifest(next,dataKey,listOf(forgedReceipt),cipher,b.ciphertextBytes) }
            assertFalse(Files.exists(manifestPath(root,next)))
            assertTrue(Files.exists(root.resolve("${next.vault}.${next.generation}.${next.sequence}.${next.id}.manifest.pending")))
            Files.write(target,original)
            assertEquals(listOf(a),store.openManifest(id,dataKey,cipher,a.ciphertextBytes))
        } finally { dataKey.fill(0) }
    }
}
