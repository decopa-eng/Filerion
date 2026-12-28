package com.decopa.filerion.core

import com.google.crypto.tink.AccessesPartialKey
import com.google.crypto.tink.InsecureSecretKeyAccess
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.streamingaead.AesGcmHkdfStreamingKey
import com.google.crypto.tink.streamingaead.AesGcmHkdfStreamingParameters
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import com.google.crypto.tink.util.SecretBytes
import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.SecureRandom
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Exact real Tink portable backup/restore integration. Synthetic data only;
 * no real Android provider, Keystore, activation or backup durability claim. */
class TinkVaultBackupCandidateTest {
    @get:Rule val temp = TemporaryFolder()
    private val quota = 4L * 1024 * 1024
    private fun objectPath(root: Path, ctx: VaultObjectContext) =
        root.resolve("${ctx.vault}.${ctx.generation}.${ctx.objectId}.${ctx.revision}.object")
    private fun manifestPath(root: Path, id: VaultManifestId) =
        root.resolve("${id.vault}.${id.generation}.${id.sequence}.${id.id}.manifest")
    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected vault access") }
        catch (e: IOException) { assertEquals("Vault object store unavailable", e.message); assertNull(e.cause) }
    }

    private class Target(private val path: Path) : NewDocumentTarget {
        override val fingerprint = "b".repeat(64)
        override fun checkEmpty() {
            if (!Files.isRegularFile(path) || Files.size(path) != 0L) throw IOException("Not empty")
        }
        override fun openOutput(): OutputStream = Files.newOutputStream(path)
        override fun openRead(): InputStream = Files.newInputStream(path)
        override fun checkAfter(expectedBytes: Long) {
            if (Files.size(path) != expectedBytes) throw IOException("Size mismatch")
        }
    }

    private data class Bundle(val source: Path, val file: Path, val id: VaultManifestId,
                              val recovery: VaultRecoveryId, val record: ByteArray,
                              val entries: List<VaultStoredObject>, val secret: ByteArray) : AutoCloseable {
        override fun close() { secret.fill(0) }
        val objectBytes: Long get() = entries.sumOf { it.ciphertextBytes }
        val size: Long get() = Files.size(file)
    }

    private fun bundle(sizes: List<Int>): Bundle {
        val root = temp.root.toPath().resolve("source-" + UUID.randomUUID())
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val vault = UUID.randomUUID()
        val id = VaultManifestId(vault, 1, 1, UUID.randomUUID())
        val recovery = VaultRecoveryId(vault, 1, UUID.randomUUID())
        val store = VaultObjectStore(root, quota, 32)
        try {
            val cipher = TinkVaultObjectCipherCandidate.fromDataKey(key)
            val entries = sizes.map { size ->
                val ctx = VaultObjectContext(vault, 1, UUID.randomUUID(), 1, size.toLong())
                store.seal(ctx, size.toLong()+8192, cipher, {
                    ByteArrayInputStream(ByteArray(size) { (it xor (it ushr 8)).toByte() })
                })
            }
            store.publishManifest(id, key, entries, cipher, entries.sumOf { it.ciphertextBytes })
            VaultRecovery.create(recovery, key).use { material ->
                val record = material.record()
                val secret = material.takeSecret()
                var transferred = false
                try {
                    val code = VaultRecoveryCode.encode(secret)
                    val target = temp.newFile().toPath()
                    val workspace = PrivateCopyStager(temp.newFolder().toPath())
                    val operation = UUID.randomUUID()
                    val receipt = store.exportBackup(id, key, recovery, record, code, cipher,
                        quota, workspace, operation, Target(target))
                    assertTrue(code.all { it == '\u0000' })
                    assertEquals(Files.size(target), receipt.evidence.bytes)
                    assertEquals(CopyPhase.COMMITTED, workspace.checkpoint(operation)?.progress?.phase)
                    assertEquals(entries.toSet(), store.openManifest(id, key, cipher,
                        entries.sumOf { it.ciphertextBytes }).toSet())
                    val result = Bundle(root,target,id,recovery,record,entries,secret)
                    transferred = true
                    return result
                } finally { if (!transferred) secret.fill(0) }
            }
        } finally { key.fill(0) }
    }

    private class DeviceKeys : VaultDeviceKeyStore {
        private val keys=mutableMapOf<VaultDeviceSlot,javax.crypto.SecretKey>()
        override fun createUnused(slot: VaultDeviceSlot) {
            check(!keys.containsKey(slot))
            keys[slot]=javax.crypto.spec.SecretKeySpec(ByteArray(32).also { SecureRandom().nextBytes(it) },"AES")
        }
        override fun existing(slot: VaultDeviceSlot)=keys[slot]
    }

    @Test fun realPortableBackupRestoresIndependentEncryptedStore() {
        bundle(listOf(0, 131073)).use { backup ->
            val root = temp.root.toPath().resolve("restored")
            val store = VaultObjectStore(root, quota, 32)
            val code = VaultRecoveryCode.encode(backup.secret)
            val entries = store.restoreBackup(backup.id, backup.recovery, code, backup.size,
                TinkVaultObjectCipherCandidate::fromDataKey, { Files.newInputStream(backup.file) })
            assertTrue(code.all { it == '\u0000' })
            assertEquals(backup.entries.toSet(), entries.toSet())
            assertArrayEquals(Files.readAllBytes(manifestPath(backup.source, backup.id)),
                Files.readAllBytes(manifestPath(root, backup.id)))
            for (entry in entries) {
                assertArrayEquals(Files.readAllBytes(objectPath(backup.source, entry.context)),
                    Files.readAllBytes(objectPath(root, entry.context)))
            }
            // A separate store and key import verify the restored snapshot, with
            // no access to the original key or original cipher instance.
            val recovered = VaultRecovery.open(backup.recovery, backup.record, backup.secret)
            try {
                val independent = TinkVaultObjectCipherCandidate.fromDataKey(recovered)
                val reopened = VaultObjectStore(root, quota, 32)
                assertEquals(entries, reopened.openManifest(backup.id,recovered,independent,backup.objectBytes))
                // Real Tink: read only after complete final authentication,
                // including empty and multi-segment content.
                for (entry in entries) {
                    val path = objectPath(root,entry.context)
                    val plain = VaultObjectStreams.readSmallStored(entry,independent,
                        VaultObjectStreams.MAX_PREVIEW_BYTES,{ Files.newInputStream(path) })
                    try {
                        assertArrayEquals(ByteArray(entry.context.plaintextBytes.toInt()) {
                            (it xor (it ushr 8)).toByte()
                        },plain)
                    } finally { plain.fill(0) }
                    val corrupted = Files.readAllBytes(path).also {
                        it[it.lastIndex] = (it.last().toInt() xor 1).toByte()
                    }
                    try {
                        VaultObjectStreams.readSmallStored(entry,independent,
                            VaultObjectStreams.MAX_PREVIEW_BYTES,{ ByteArrayInputStream(corrupted) }).fill(0)
                        fail("Tampered preview must not return plaintext")
                    } catch (e: IOException) {
                        assertEquals("Vault object unavailable",e.message)
                    }
                }
            } finally { recovered.fill(0) }
            val records=VaultDeviceRecordStore(temp.root.toPath().resolve("append-device"),VaultDeviceKeys(DeviceKeys()))
            val slot=VaultDeviceSlot(backup.id.vault,backup.id.generation,UUID.randomUUID())
            val bound=store.bindRecoveredSnapshot(backup.id,backup.recovery,backup.record,
                VaultRecoveryCode.encode(backup.secret),slot,records,TinkVaultObjectCipherCandidate::fromDataKey,
                backup.objectBytes)
            val next=backup.id.copy(sequence=backup.id.sequence+1,id=UUID.randomUUID())
            val context=VaultObjectContext(backup.id.vault,backup.id.generation,UUID.randomUUID(),1,8193)
            val addition=store.addBoundObject(bound,next,context,records,TinkVaultObjectCipherCandidate::fromDataKey,
                16384,backup.objectBytes+16384,{ ByteArrayInputStream(ByteArray(8193){7}) })
            assertEquals(VaultSnapshotBinding(next,slot),addition.binding)
            assertEquals((entries+addition.member).toSet(),store.openBoundSnapshot(addition.binding,records,
                TinkVaultObjectCipherCandidate::fromDataKey,backup.objectBytes+16384).toSet())
            assertEquals(entries,store.openBoundSnapshot(bound,records,
                TinkVaultObjectCipherCandidate::fromDataKey,backup.objectBytes))
            val added=store.readBoundObject(addition.binding,addition.member,records,
                TinkVaultObjectCipherCandidate::fromDataKey,8193)
            try { assertArrayEquals(ByteArray(8193){7},added) } finally { added.fill(0) }
            val repeat = VaultRecoveryCode.encode(backup.secret)
            denied { store.restoreBackup(backup.id,backup.recovery,repeat,backup.size,
                { error("Existing store") }, { error("Must not read") }) }
            assertTrue(repeat.all { it == '\u0000' })
        }
    }

    @Test fun realBackupRejectsTamperWrongCodeAndIncompleteArchive() {
        bundle(listOf(8193)).use { backup ->
            val original = Files.readAllBytes(backup.file)
            fun reject(name: String, bytes: ByteArray,
                       code: CharArray = VaultRecoveryCode.encode(backup.secret),
                       expectStage: Boolean = true) {
                val root = temp.root.toPath().resolve(name)
                val store = VaultObjectStore(root, quota, 32)
                denied { store.restoreBackup(backup.id,backup.recovery,code,quota,
                    TinkVaultObjectCipherCandidate::fromDataKey, { ByteArrayInputStream(bytes) }) }
                assertTrue(code.all { it == '\u0000' })
                assertEquals(expectStage,Files.exists(root))
                assertFalse(Files.exists(manifestPath(root,backup.id)))
                assertFalse(Files.exists(objectPath(root,backup.entries.single().context)))
            }
            val wrong = VaultRecoveryCode.encode(backup.secret).also {
                it[0] = if (it[0] == 'A') 'B' else 'A'
            }
            reject("wrong-code",original,wrong,false)
            reject("changed-tag",original.copyOf().also {
                it[it.lastIndex] = (it.last().toInt() xor 1).toByte()
            })
            reject("truncated",original.copyOf(original.size-1))
            reject("trailing",original+byteArrayOf(0))
            assertArrayEquals(original,Files.readAllBytes(backup.file))
        }
    }

    /** Compatibility with the previous candidate, not a production format
     * admission. Keep legacy registration confined to this test. */
    @AccessesPartialKey
    private fun legacy(key: ByteArray): StreamingAead {
        StreamingAeadConfig.register()
        val params = AesGcmHkdfStreamingParameters.builder()
            .setKeySizeBytes(32).setDerivedAesGcmKeySizeBytes(16)
            .setHkdfHashType(AesGcmHkdfStreamingParameters.HashType.SHA256)
            .setCiphertextSegmentSizeBytes(4096).build()
        val imported = AesGcmHkdfStreamingKey.create(params,
            SecretBytes.copyFrom(key,InsecureSecretKeyAccess.get()))
        val handle = KeysetHandle.newBuilder()
            .addEntry(KeysetHandle.importKey(imported).withRandomId().makePrimary()).build()
        return handle.getPrimitive(RegistryConfiguration.get(),StreamingAead::class.java)
    }

    @Test fun scopedConfigurationInteroperatesWithPreviousRegistryCandidate() {
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val data = ByteArray(8193) { (it xor (it ushr 8)).toByte() }
        val aad = VaultObjectContext(UUID.randomUUID(),1,UUID.randomUUID(),1,data.size.toLong()).aad()
        try {
            val scoped = TinkVaultObjectCipherCandidate.fromDataKey(key)
            val scopedBytes = ByteArrayOutputStream().also { out ->
                scoped.encrypting(out,aad).use { it.write(data) }
            }.toByteArray()
            val previous = legacy(key)
            val legacyBytes = ByteArrayOutputStream().also { out ->
                previous.newEncryptingStream(out,aad).use { it.write(data) }
            }.toByteArray()
            assertArrayEquals(data,previous.newDecryptingStream(ByteArrayInputStream(scopedBytes),aad)
                .use { it.readBytes() })
            assertArrayEquals(data,scoped.decrypting(ByteArrayInputStream(legacyBytes),aad)
                .use { it.readBytes() })
        } finally { key.fill(0); data.fill(0) }
    }
}
