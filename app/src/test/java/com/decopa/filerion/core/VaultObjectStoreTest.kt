package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VaultObjectStoreTest {
    @get:Rule val temp = TemporaryFolder()

    /** Synthetic framing only, NOT encryption. The real Tink candidate is
     * exercised independently; these tests cover filesystem orchestration. */
    private class FixtureCipher(private val failRead: Boolean = false) : VaultObjectCipher {
        override fun encrypting(sink: OutputStream, aad: ByteArray): OutputStream {
            sink.write(42)
            return sink
        }
        override fun decrypting(source: InputStream, aad: ByteArray): InputStream {
            if (failRead || source.read() != 42) throw IOException("fixture read")
            return source
        }
    }

    private fun context() = VaultObjectContext(UUID.randomUUID(), 1, UUID.randomUUID(), 1, 3)
    private fun stem(ctx: VaultObjectContext) = "${ctx.vault}.${ctx.generation}.${ctx.objectId}.${ctx.revision}"
    private fun input() = ByteArrayInputStream(byteArrayOf(1, 2, 3))
    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected publication") }
        catch (e: IOException) { assertEquals("Vault object store unavailable", e.message); assertNull(e.cause) }
    }

    @Test fun verifiedExclusivePublicationAndConservativeQuota() {
        val root = temp.root.toPath().resolve("objects")
        val ctx = context()
        val store = VaultObjectStore(root, 20, 8)
        val receipt = store.seal(ctx, 8, FixtureCipher(), ::input)
        val target = root.resolve(stem(ctx) + ".object")
        assertEquals(ctx, receipt.context)
        assertEquals(4L, receipt.ciphertextBytes)
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(byteArrayOf(42, 1, 2, 3))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        assertEquals(hash, receipt.evidence.sha256)
        assertArrayEquals(byteArrayOf(42, 1, 2, 3), Files.readAllBytes(target))
        assertFalse(Files.exists(root.resolve(stem(ctx) + ".pending")))
        // A fresh owner cannot replace a prior object even if length matches.
        denied { VaultObjectStore(root, 20, 8).seal(ctx, 8, FixtureCipher(),
            { error("Must not open source") }) }
        val second = ctx.copy(revision = 2)
        assertEquals(4L, store.seal(second, 8, FixtureCipher(), ::input).ciphertextBytes)
        denied { store.seal(ctx.copy(revision = 3), 8, FixtureCipher(),
            { error("Quota must precede source") }) }
        assertArrayEquals(byteArrayOf(42, 1, 2, 3), Files.readAllBytes(target))
    }

    @Test fun failedAndInterruptedStagesNeverPublishOrReplace() {
        val root = temp.newFolder().toPath()
        val ctx = context()
        val store = VaultObjectStore(root, 1024, 8)
        val pending = root.resolve(stem(ctx) + ".pending")
        val target = root.resolve(stem(ctx) + ".object")
        denied { store.seal(ctx, 8, FixtureCipher(true), ::input) }
        assertTrue(Files.isRegularFile(pending))
        assertFalse(Files.exists(target))
        val preserved = Files.readAllBytes(pending)
        denied { store.seal(ctx, 8, FixtureCipher(), { error("Must not retry") }) }
        assertArrayEquals(preserved, Files.readAllBytes(pending))
        val next = ctx.copy(revision = 2)
        val other = root.resolve(stem(next) + ".object")
        Files.createSymbolicLink(other, pending)
        denied { store.seal(next, 8, FixtureCipher(), { error("Must not follow symlink") }) }
        assertTrue(Files.isSymbolicLink(other))
        val cancelled = ctx.copy(revision = 3)
        try {
            store.seal(cancelled, 8, FixtureCipher(), { error("Must not open") }, { true })
            fail("Expected cancellation")
        } catch (_: StagedCopy.Cancelled) { }
        assertFalse(Files.exists(root.resolve(stem(cancelled) + ".object")))
        assertFalse(Files.exists(root.resolve(stem(cancelled) + ".pending")))
    }

    @Test fun authenticatedInventoryChecksExactFilesAndIgnoresOrphans() {
        val root = temp.newFolder().toPath()
        val ctx = context()
        val store = VaultObjectStore(root, 1024, 16)
        val receipt = store.seal(ctx, 8, FixtureCipher(), ::input)
        val id = VaultManifestId(ctx.vault, ctx.generation, 1, UUID.randomUUID())
        val key = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        try {
            val sealed = VaultManifest.seal(id, key, listOf(receipt))
            val target = root.resolve(stem(ctx) + ".object")
            Files.write(root.resolve("unknown.pending"), byteArrayOf(9))
            Files.write(root.resolve("unknown.object"), byteArrayOf(9))
            assertEquals(listOf(receipt), store.verifyManifest(id, key, sealed, FixtureCipher(), 4))
            denied { store.verifyManifest(id, key, sealed, FixtureCipher(), 3) }
            denied { store.verifyManifest(id.copy(sequence = 2), key, sealed, FixtureCipher(), 4) }
            denied { store.verifyManifest(id, key, sealed, FixtureCipher(true), 4) }
            // Same length and valid synthetic framing, but wrong ciphertext hash.
            val original = Files.readAllBytes(target)
            Files.write(target, byteArrayOf(42, 1, 2, 9))
            denied { store.verifyManifest(id, key, sealed, FixtureCipher(), 4) }
            Files.write(target, original + byteArrayOf(9))
            denied { store.verifyManifest(id, key, sealed, FixtureCipher(), 8) }
            Files.delete(target)
            denied { store.verifyManifest(id, key, sealed, FixtureCipher(), 4) }
            val pending = root.resolve(stem(ctx) + ".pending")
            Files.write(pending, original)
            denied { store.verifyManifest(id, key, sealed, FixtureCipher(), 4) }
            Files.createSymbolicLink(target, pending)
            denied { store.verifyManifest(id, key, sealed, FixtureCipher(), 4) }
            assertTrue(Files.isSymbolicLink(target))
            assertArrayEquals(original, Files.readAllBytes(pending))
        } finally { key.fill(0) }
    }

    @Test fun inventoryPreflightsAllEntriesBeforeAnyCipherRead() {
        val root = temp.newFolder().toPath()
        val ctx = context()
        val store = VaultObjectStore(root, 1024, 16)
        val a = store.seal(ctx, 8, FixtureCipher(), ::input)
        val b = store.seal(ctx.copy(objectId = UUID.randomUUID()), 8, FixtureCipher(), ::input)
        val id = VaultManifestId(ctx.vault, ctx.generation, 1, UUID.randomUUID())
        val key = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        var reads = 0
        val reader = object : VaultObjectCipher {
            override fun encrypting(sink: OutputStream, aad: ByteArray): OutputStream =
                error("Read-only verification")
            override fun decrypting(source: InputStream, aad: ByteArray): InputStream {
                reads++
                return FixtureCipher().decrypting(source, aad)
            }
        }
        try {
            val sealed = VaultManifest.seal(id, key, listOf(a, b))
            denied { store.verifyManifest(id, key, sealed, reader, 7) }
            assertEquals(0, reads)
            val bad = sealed.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
            denied { store.verifyManifest(id, key, bad, reader, 8) }
            assertEquals(0, reads)
            try {
                store.verifyManifest(id, key, sealed, reader, 8) { true }
                fail("Expected cancellation")
            } catch (_: StagedCopy.Cancelled) { }
            assertEquals(0, reads)
            assertEquals(setOf(a, b), store.verifyManifest(id, key, sealed, reader, 8).toSet())
            assertEquals(2, reads)
        } finally { key.fill(0) }
    }

    private fun manifestStem(id: VaultManifestId) =
        "${id.vault}.${id.generation}.${id.sequence}.${id.id}"

    @Test fun exclusiveManifestPublicationAndHistoricalRead() {
        val root = temp.root.toPath().resolve("manifest-store")
        val store = VaultObjectStore(root, 4096, 16)
        val ctx = context()
        val a = store.seal(ctx, 8, FixtureCipher(), ::input)
        val b = store.seal(ctx.copy(revision = 2), 8, FixtureCipher(), ::input)
        val id = VaultManifestId(ctx.vault, ctx.generation, 1, UUID.randomUUID())
        val next = id.copy(sequence = 2, id = UUID.randomUUID())
        val key = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        try {
            assertEquals(id, store.publishManifest(id, key, listOf(a), FixtureCipher(), 4))
            val old = root.resolve(manifestStem(id) + ".manifest")
            val original = Files.readAllBytes(old)
            assertEquals(VaultManifest.encodedSize(1), original.size)
            assertFalse(Files.exists(root.resolve(manifestStem(id) + ".manifest.pending")))
            denied { store.publishManifest(id, key, listOf(b), FixtureCipher(), 4) }
            assertArrayEquals(original, Files.readAllBytes(old))
            assertEquals(next, store.publishManifest(next, key, listOf(b), FixtureCipher(), 4))
            val reopened = VaultObjectStore(root, 4096, 16)
            assertEquals(listOf(a), reopened.openManifest(id, key, FixtureCipher(), 4))
            assertEquals(listOf(b), reopened.openManifest(next, key, FixtureCipher(), 4))
            Files.write(old, original.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() })
            denied { reopened.openManifest(id, key, FixtureCipher(), 4) }
            assertEquals(listOf(b), reopened.openManifest(next, key, FixtureCipher(), 4))
        } finally { key.fill(0) }
    }

    @Test fun manifestFailurePreservesPendingAndNeverAuthorizesIt() {
        val root = temp.newFolder().toPath()
        val store = VaultObjectStore(root, 4096, 16)
        val ctx = context()
        val a = store.seal(ctx, 8, FixtureCipher(), ::input)
        val id = VaultManifestId(ctx.vault, ctx.generation, 1, UUID.randomUUID())
        val key = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val pending = root.resolve(manifestStem(id) + ".manifest.pending")
        val final = root.resolve(manifestStem(id) + ".manifest")
        try {
            denied { store.publishManifest(id, key, listOf(a), FixtureCipher(), 3) }
            assertFalse(Files.exists(pending))
            denied { store.publishManifest(id, key, listOf(a), FixtureCipher(true), 4) }
            assertTrue(Files.isRegularFile(pending))
            assertFalse(Files.exists(final))
            val bytes = Files.readAllBytes(pending)
            denied { store.openManifest(id, key, FixtureCipher(), 4) }
            denied { store.publishManifest(id, key, listOf(a), FixtureCipher(), 4) }
            assertArrayEquals(bytes, Files.readAllBytes(pending))
            val next = id.copy(id = UUID.randomUUID())
            try {
                store.publishManifest(next, key, listOf(a), FixtureCipher(), 4) { true }
                fail("Expected cancellation")
            } catch (_: StagedCopy.Cancelled) { }
            assertFalse(Files.exists(root.resolve(manifestStem(next) + ".manifest.pending")))
            // No symlink or oversized snapshot accepted even with correct identity.
            Files.createSymbolicLink(final, pending)
            denied { store.openManifest(id, key, FixtureCipher(), 4) }
            Files.delete(final)
            Files.write(final, ByteArray(VaultManifest.MAX_BYTES + 1))
            denied { store.openManifest(id, key, FixtureCipher(), 4) }
        } finally { key.fill(0) }
    }

    private class BackupTarget(private val path: java.nio.file.Path) : NewDocumentTarget {
        override val fingerprint = "b".repeat(64)
        override fun checkEmpty() {
            if (!Files.isRegularFile(path) || Files.size(path) != 0L) throw IOException("Target not empty")
        }
        override fun openOutput(): OutputStream = Files.newOutputStream(path)
        override fun openRead(): InputStream = Files.newInputStream(path)
        override fun checkAfter(expectedBytes: Long) {
            if (Files.size(path) != expectedBytes) throw IOException("Target size mismatch")
        }
    }

    @Test fun backupExportsExactAuthenticatedSnapshotAndSeparateRecoveryRecord() {
        val root = temp.newFolder().toPath()
        val store = VaultObjectStore(root, 4096, 16)
        val ctx = context()
        val key = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val id = VaultManifestId(ctx.vault, ctx.generation, 1, UUID.randomUUID())
        val recovery = VaultRecoveryId(ctx.vault, ctx.generation, UUID.randomUUID())
        try {
            val a = store.seal(ctx, 8, FixtureCipher(), ::input)
            val b = store.seal(ctx.copy(objectId = UUID.randomUUID()), 8, FixtureCipher(), ::input)
            store.publishManifest(id, key, listOf(b, a), FixtureCipher(), 8)
            val manifest = Files.readAllBytes(root.resolve(manifestStem(id) + ".manifest"))
            Files.write(root.resolve("unknown.object"), byteArrayOf(99))
            VaultRecovery.create(recovery, key).use { material ->
                val record = material.record()
                val secret = material.takeSecret()
                try {
                    val code = VaultRecoveryCode.encode(secret)
                    val target = temp.newFile().toPath()
                    val operation = UUID.randomUUID()
                    val workspace = PrivateCopyStager(temp.newFolder().toPath())
                    val expected = VaultBackup.prefix(record, manifest) +
                        listOf(a, b).sortedBy { it.context.objectId }
                            .fold(ByteArray(0)) { bytes, entry ->
                                bytes + Files.readAllBytes(root.resolve(stem(entry.context) + ".object"))
                            }
                    val receipt = store.exportBackup(id, key, recovery, record, code, FixtureCipher(),
                        expected.size.toLong(), workspace, operation, BackupTarget(target))
                    assertArrayEquals(expected, Files.readAllBytes(target))
                    assertEquals(expected.size.toLong(), receipt.evidence.bytes)
                    assertEquals(CopyPhase.COMMITTED, workspace.checkpoint(operation)?.progress?.phase)
                    assertTrue(code.all { it == '\u0000' })
                    assertArrayEquals(manifest, Files.readAllBytes(root.resolve(manifestStem(id) + ".manifest")))
                    assertEquals(setOf(a,b), store.openManifest(id,key,FixtureCipher(),8).toSet())
                    val restoredRoot = temp.root.toPath().resolve("restored")
                    val restored = VaultObjectStore(restoredRoot,4096,16)
                    val reentry = VaultRecoveryCode.encode(secret)
                    assertEquals(setOf(a,b), restored.restoreBackup(id,recovery,reentry,
                        expected.size.toLong(), { recovered ->
                            assertArrayEquals(key,recovered)
                            FixtureCipher()
                        }, { Files.newInputStream(target) }).toSet())
                    assertTrue(reentry.all { it == '\u0000' })
                    assertEquals(setOf(a,b), restored.openManifest(id,key,FixtureCipher(),8).toSet())
                    assertArrayEquals(manifest, Files.readAllBytes(restoredRoot.resolve(manifestStem(id)+".manifest")))
                    assertFalse(Files.exists(restoredRoot.resolve("unknown.object")))
                    assertArrayEquals(expected, Files.readAllBytes(target))
                    val repeatCode = VaultRecoveryCode.encode(secret)
                    denied { restored.restoreBackup(id,recovery,repeatCode,expected.size.toLong(),
                        { error("Must not create cipher") }, { error("Must not open backup") }) }
                    assertTrue(repeatCode.all { it == '\u0000' })
                } finally { secret.fill(0) }
            }
        } finally { key.fill(0) }
    }

    @Test fun backupDeniesWrongRecoveryBudgetAndCorruptSourceBeforeTargetWrite() {
        val root = temp.newFolder().toPath()
        val store = VaultObjectStore(root,4096,16)
        val ctx = context()
        val key = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val id = VaultManifestId(ctx.vault,ctx.generation,1,UUID.randomUUID())
        val recovery = VaultRecoveryId(ctx.vault,ctx.generation,UUID.randomUUID())
        val workspace = PrivateCopyStager(temp.newFolder().toPath())
        val target = temp.newFile().toPath()
        try {
            val a = store.seal(ctx,8,FixtureCipher(),::input)
            store.publishManifest(id,key,listOf(a),FixtureCipher(),4)
            VaultRecovery.create(recovery,key).use { material ->
                val record = material.record()
                val secret = material.takeSecret()
                try {
                    fun reject(code: CharArray, limit: Long) {
                        val op = UUID.randomUUID()
                        denied { store.exportBackup(id,key,recovery,record,code,FixtureCipher(),
                            limit,workspace,op,BackupTarget(target)) }
                        assertTrue(code.all { it == '\u0000' })
                        assertNull(workspace.checkpoint(op))
                        assertEquals(0L, Files.size(target))
                    }
                    val wrong = VaultRecoveryCode.encode(secret).also {
                        it[0] = if (it[0] == 'A') 'B' else 'A'
                    }
                    reject(wrong,4096)
                    reject(VaultRecoveryCode.encode(secret),1)
                    Files.write(root.resolve(stem(ctx)+".object"),byteArrayOf(42,1,2,9))
                    reject(VaultRecoveryCode.encode(secret),4096)
                } finally { secret.fill(0) }
            }
        } finally { key.fill(0) }
    }

    @Test fun restoreRejectsUnauthenticatedIncompleteAndTrailingBackup() {
        val ctx = context()
        val key = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val id = VaultManifestId(ctx.vault,ctx.generation,1,UUID.randomUUID())
        val recovery = VaultRecoveryId(ctx.vault,ctx.generation,UUID.randomUUID())
        val source = VaultObjectStore(temp.newFolder().toPath(),4096,16)
        try {
            val a = source.seal(ctx,8,FixtureCipher(),::input)
            val manifest = VaultManifest.seal(id,key,listOf(a))
            VaultRecovery.create(recovery,key).use { material ->
                val secret = material.takeSecret()
                try {
                    val prefix = VaultBackup.prefix(material.record(),manifest)
                    val bundle = prefix + byteArrayOf(42,1,2,3)
                    fun reject(name: String, bytes: ByteArray, code: CharArray = VaultRecoveryCode.encode(secret),
                               limit: Long = 4096, expected: VaultManifestId = id,
                               expectDirectory: Boolean = false, closeFails: Boolean = false) {
                        val root = temp.root.toPath().resolve(name)
                        val target = VaultObjectStore(root,4096,16)
                        denied { target.restoreBackup(expected,recovery,code,limit,{ FixtureCipher() },{
                            object : ByteArrayInputStream(bytes) {
                                override fun close() {
                                    if (closeFails) throw IOException("Fixture close failure")
                                    super.close()
                                }
                            }
                        }) }
                        assertTrue(code.all { it == '\u0000' })
                        assertEquals(expectDirectory,Files.exists(root))
                        assertFalse(Files.exists(root.resolve(manifestStem(id)+".manifest")))
                        assertFalse(Files.exists(root.resolve(stem(ctx)+".object")))
                    }
                    val wrong = VaultRecoveryCode.encode(secret).also {
                        it[0] = if (it[0] == 'A') 'B' else 'A'
                    }
                    reject("wrong-code",bundle,wrong)
                    reject("wrong-identity",bundle,expected=id.copy(sequence=2))
                    reject("budget",bundle,limit=bundle.size.toLong()-1)
                    reject("bad-header",bundle.copyOf().also { it[0]=0 })
                    reject("oversize-header",bundle.copyOf().also {
                        java.nio.ByteBuffer.wrap(it).putInt(5,Int.MAX_VALUE)
                    })
                    reject("truncated",bundle.copyOf(bundle.size-1),expectDirectory=true)
                    reject("changed",bundle.copyOf().also { it[it.lastIndex]=9 },expectDirectory=true)
                    reject("trailing",bundle+byteArrayOf(9),expectDirectory=true)
                    reject("close-failure",bundle,expectDirectory=true,closeFails=true)
                } finally { secret.fill(0) }
            }
        } finally { key.fill(0) }
    }

    private class BindingKeys : VaultDeviceKeyStore {
        private val entries = mutableMapOf<VaultDeviceSlot, javax.crypto.SecretKey>()
        var creates = 0
        override fun createUnused(slot: VaultDeviceSlot) {
            check(!entries.containsKey(slot))
            creates++
            entries[slot] = javax.crypto.spec.SecretKeySpec(
                ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }, "AES")
        }
        var onLookup: () -> Unit = {}
        override fun existing(slot: VaultDeviceSlot): javax.crypto.SecretKey? {
            onLookup()
            return entries[slot]
        }
    }

    @Test fun recoveredSnapshotBindingRequiresFullVerificationAndFreshSlot() {
        val root = temp.newFolder().toPath()
        val recordRoot = temp.root.toPath().resolve("device-records")
        val store = VaultObjectStore(root,4096,16)
        val backend = BindingKeys()
        val records = VaultDeviceRecordStore(recordRoot,VaultDeviceKeys(backend))
        val ctx = context()
        val key = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val id = VaultManifestId(ctx.vault,ctx.generation,1,UUID.randomUUID())
        val recovery = VaultRecoveryId(ctx.vault,ctx.generation,UUID.randomUUID())
        val slot = VaultDeviceSlot(ctx.vault,ctx.generation,UUID.randomUUID())
        try {
            val a = store.seal(ctx,8,FixtureCipher(),::input)
            store.publishManifest(id,key,listOf(a),FixtureCipher(),4)
            VaultRecovery.create(recovery,key).use { material ->
                val secret = material.takeSecret()
                try {
                    val record = material.record()
                    fun bind(code: CharArray, destination: VaultDeviceSlot = slot,
                             selected: VaultManifestId = id, limit: Long = 4) =
                        store.bindRecoveredSnapshot(selected,recovery,record,code,destination,records,
                            { recovered -> assertArrayEquals(key,recovered); FixtureCipher() },limit)
                    fun reject(code: CharArray, destination: VaultDeviceSlot = slot,
                               selected: VaultManifestId = id, limit: Long = 4) {
                        denied { bind(code,destination,selected,limit) }
                        assertTrue(code.all { it == '\u0000' })
                    }
                    val wrong = VaultRecoveryCode.encode(secret).also {
                        it[0] = if (it[0] == 'A') 'B' else 'A'
                    }
                    reject(wrong)
                    reject(VaultRecoveryCode.encode(secret),slot.copy(generation=2))
                    reject(VaultRecoveryCode.encode(secret),selected=id.copy(sequence=2))
                    reject(VaultRecoveryCode.encode(secret),limit=3)
                    val path = root.resolve(stem(ctx)+".object")
                    val original = Files.readAllBytes(path)
                    Files.write(path,byteArrayOf(42,1,2,9))
                    reject(VaultRecoveryCode.encode(secret))
                    assertEquals(0,backend.creates)
                    assertFalse(Files.exists(recordRoot))
                    Files.write(path,original)
                    val code = VaultRecoveryCode.encode(secret)
                    val binding = bind(code)
                    assertEquals(VaultSnapshotBinding(id,slot),binding)
                    assertTrue(code.all { it == '\u0000' })
                    assertEquals(1,backend.creates)
                    assertEquals(listOf(a),store.openBoundSnapshot(binding,records,
                        { recovered -> assertArrayEquals(key,recovered); FixtureCipher() },4))
                    reject(VaultRecoveryCode.encode(secret))
                    assertEquals(1,backend.creates)
                    Files.write(path,byteArrayOf(42,1,2,9))
                    denied { store.openBoundSnapshot(binding,records,{ FixtureCipher() },4) }
                    assertEquals(1,backend.creates)
                } finally { secret.fill(0) }
            }
        } finally { key.fill(0) }
    }

    @Test fun smallBoundReadRequiresExactMembershipAndCompleteCiphertext() {
        val root = temp.newFolder().toPath()
        val backend = BindingKeys()
        val records = VaultDeviceRecordStore(temp.root.toPath().resolve("preview-records"),
            VaultDeviceKeys(backend))
        val store = VaultObjectStore(root,4096,16)
        val ctx = context()
        val key = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val id = VaultManifestId(ctx.vault,ctx.generation,1,UUID.randomUUID())
        val slot = VaultDeviceSlot(ctx.vault,ctx.generation,UUID.randomUUID())
        try {
            val a = store.seal(ctx,8,FixtureCipher(),::input)
            val empty = store.seal(ctx.copy(objectId=UUID.randomUUID(),plaintextBytes=0),8,
                FixtureCipher(),{ ByteArrayInputStream(ByteArray(0)) })
            val orphan = store.seal(ctx.copy(revision=2),8,FixtureCipher(),::input)
            store.publishManifest(id,key,listOf(a,empty),FixtureCipher(),5)
            records.provision(slot,key)
            val binding = VaultSnapshotBinding(id,slot)
            fun read(entry: VaultStoredObject = a, limit: Int = 3) =
                store.readBoundObject(binding,entry,records,
                    { recovered -> assertArrayEquals(key,recovered); FixtureCipher() },limit)
            denied { read(orphan) }
            denied { read(a,2) }
            denied { read(a,VaultObjectStreams.MAX_PREVIEW_BYTES+1) }
            denied { read(a.copy(evidence=StagedCopyEvidence(4,"0".repeat(64)))) }
            val opened = read()
            try { assertArrayEquals(byteArrayOf(1,2,3),opened) } finally { opened.fill(0) }
            assertEquals(0,read(empty,0).size)
            // A corrupt unrelated member must not cause a complete rescan on
            // this explicitly selected read. The whole-vault check still fails.
            val emptyPath = root.resolve(stem(empty.context)+".object")
            Files.write(emptyPath,byteArrayOf(99))
            val selected = read()
            try { assertArrayEquals(byteArrayOf(1,2,3),selected) } finally { selected.fill(0) }
            denied { store.openBoundSnapshot(binding,records,{ FixtureCipher() },5) }
            val path = root.resolve(stem(ctx)+".object")
            Files.write(path,byteArrayOf(42,1,2,9))
            denied { read() }
            assertEquals(1,backend.creates)
        } finally { key.fill(0) }
    }

    @Test fun boundAdditionPublishesOnlyCompleteNewSnapshotAndPreservesPrevious() {
        val root=temp.newFolder().toPath()
        val records=VaultDeviceRecordStore(temp.root.toPath().resolve("add-records"),
            VaultDeviceKeys(BindingKeys()))
        val store=VaultObjectStore(root,4096,16)
        val ctx=context()
        val key=ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val id=VaultManifestId(ctx.vault,ctx.generation,1,UUID.randomUUID())
        val slot=VaultDeviceSlot(ctx.vault,ctx.generation,UUID.randomUUID())
        val binding=VaultSnapshotBinding(id,slot)
        val next=id.copy(sequence=2,id=UUID.randomUUID())
        val added=ctx.copy(objectId=UUID.randomUUID())
        try {
            val first=store.seal(ctx,8,FixtureCipher(),::input)
            store.publishManifest(id,key,listOf(first),FixtureCipher(),4)
            records.provision(slot,key)
            val oldPath=root.resolve(manifestStem(id)+".manifest")
            val oldBytes=Files.readAllBytes(oldPath)
            fun add(selected: VaultManifestId=next, member: VaultObjectContext=added,
                    budget: Long=12, source: ()->InputStream=::input) =
                store.addBoundObject(binding,selected,member,records,{ FixtureCipher() },8,budget,source)
            denied { add(selected=next.copy(sequence=3),source={ error("Must not open") }) }
            denied { add(member=ctx,source={ error("Must not open") }) }
            denied { add(budget=11,source={ error("Must not open") }) }
            denied { VaultObjectStore(root,4096,5).addBoundObject(binding,next,added,records,
                { FixtureCipher() },8,12,{ error("Quota before source") }) }
            val result=add(source={
                denied { store.openBoundSnapshot(binding,records,{ FixtureCipher() },4) }
                input()
            })
            assertEquals(VaultSnapshotBinding(next,slot),result.binding)
            assertEquals(setOf(first,result.member),store.openBoundSnapshot(result.binding,records,
                { FixtureCipher() },8).toSet())
            assertEquals(listOf(first),store.openBoundSnapshot(binding,records,{ FixtureCipher() },4))
            assertArrayEquals(oldBytes,Files.readAllBytes(oldPath))
            denied { add(source={ error("Must not retry") }) }
            val failed=next.copy(id=UUID.randomUUID())
            val orphan=added.copy(objectId=UUID.randomUUID())
            val firstPath=root.resolve(stem(ctx)+".object")
            val original=Files.readAllBytes(firstPath)
            Files.write(firstPath,byteArrayOf(42,1,2,9))
            denied { add(failed,orphan) }
            assertFalse(Files.exists(root.resolve(manifestStem(failed)+".manifest")))
            assertTrue(Files.isRegularFile(root.resolve(stem(orphan)+".object")))
            assertArrayEquals(oldBytes,Files.readAllBytes(oldPath))
            Files.write(firstPath,original)
            assertEquals(listOf(first),store.openBoundSnapshot(binding,records,{ FixtureCipher() },4))
        } finally { key.fill(0) }
    }

    @Test fun boundInventoryAuthenticatesMetadataWithoutScanningObjects() {
        val root=temp.newFolder().toPath()
        val backend=BindingKeys()
        val records=VaultDeviceRecordStore(temp.root.toPath().resolve("inventory-records"),
            VaultDeviceKeys(backend))
        val store=VaultObjectStore(root,4096,16)
        val ctx=context()
        val key=ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val id=VaultManifestId(ctx.vault,ctx.generation,1,UUID.randomUUID())
        val slot=VaultDeviceSlot(ctx.vault,ctx.generation,UUID.randomUUID())
        val binding=VaultSnapshotBinding(id,slot)
        try {
            val a=store.seal(ctx,8,FixtureCipher(),::input)
            store.publishManifest(id,key,listOf(a),FixtureCipher(),4)
            records.provision(slot,key)
            val expected=VaultInventory(binding,listOf(a),3,4)
            assertEquals(expected,store.readBoundInventory(binding,records))
            denied { store.readBoundInventory(binding.copy(slot=slot.copy(id=UUID.randomUUID())),records) }
            denied { store.readBoundInventory(binding.copy(manifest=id.copy(sequence=2)),records) }
            // Intentionally absent object: authenticated membership can still
            // be displayed, but must never be represented as verified content.
            Files.delete(root.resolve(stem(ctx)+".object"))
            assertEquals(expected,store.readBoundInventory(binding,records))
            denied { store.openBoundSnapshot(binding,records,{ FixtureCipher() },4) }
            denied { store.readBoundObject(binding,a,records,{ FixtureCipher() },3) }
            denied { VaultObjectStore(root,3,16).readBoundInventory(binding,records) }
            try {
                store.readBoundInventory(binding,records,{ true })
                fail("Expected cancellation")
            } catch (_: StagedCopy.Cancelled) { }
            val manifest=root.resolve(manifestStem(id)+".manifest")
            Files.write(manifest,Files.readAllBytes(manifest).also {
                it[it.lastIndex]=(it.last().toInt() xor 1).toByte()
            })
            denied { store.readBoundInventory(binding,records) }
            assertEquals(1,backend.creates)
        } finally { key.fill(0) }
    }
    @Test fun cancelledDeviceKeyLookupStopsAllBoundOperationsBeforeCipherOrSourceAccess() {
        val root = temp.newFolder().toPath()
        val recordRoot = temp.root.toPath().resolve("cancelled-key-records")
        val backend = BindingKeys()
        val records = VaultDeviceRecordStore(recordRoot,VaultDeviceKeys(backend))
        val store = VaultObjectStore(root,4096,16)
        val ctx = context()
        val key = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val id = VaultManifestId(ctx.vault,ctx.generation,1,UUID.randomUUID())
        val slot = VaultDeviceSlot(ctx.vault,ctx.generation,UUID.randomUUID())
        val binding = VaultSnapshotBinding(id,slot)
        try {
            val entry = store.seal(ctx,8,FixtureCipher(),::input)
            store.publishManifest(id,key,listOf(entry),FixtureCipher(),4)
            records.provision(slot,key)
            val next = id.copy(sequence=2,id=UUID.randomUUID())
            val added = ctx.copy(objectId=UUID.randomUUID())
            val recordPath = recordRoot.resolve("${slot.vault}.${slot.generation}.${slot.id}.record")
            val original = Files.readAllBytes(recordPath)
            var stop = false
            var lookups = 0
            backend.onLookup = { lookups++; stop = true }
            val stopped = { stop }
            val noCipher: (ByteArray) -> VaultObjectCipher = { error("Cancelled key reached cipher") }
            val actions: List<() -> Unit> = listOf(
                { records.open(slot,stopped).fill(0) },
                { store.readBoundInventory(binding,records,stopped) },
                { store.openBoundSnapshot(binding,records,noCipher,4,stopped) },
                { store.readBoundObject(binding,entry,records,noCipher,3,stopped).fill(0) },
                { store.addBoundObject(binding,next,added,records,noCipher,8,12,
                    { error("Cancelled key reached source") },stopped) }
            )
            for ((index,action) in actions.withIndex()) {
                stop = false
                try { action(); fail("Cancelled key delivered success") }
                catch (_: StagedCopy.Cancelled) {}
                assertEquals(index+1,lookups)
            }
            assertFalse(Files.exists(root.resolve(stem(added)+".object")))
            assertFalse(Files.exists(root.resolve(stem(added)+".pending")))
            assertFalse(Files.exists(root.resolve(manifestStem(next)+".manifest")))
            assertFalse(Files.exists(root.resolve(manifestStem(next)+".manifest.pending")))
            assertArrayEquals(original,Files.readAllBytes(recordPath))
            assertEquals(1,backend.creates)
            stop = false
            backend.onLookup = {}
            assertEquals(listOf(entry),store.openBoundSnapshot(binding,records,{ FixtureCipher() },4))
            val opened = store.readBoundObject(binding,entry,records,{ FixtureCipher() },3)
            try { assertArrayEquals(byteArrayOf(1,2,3),opened) } finally { opened.fill(0) }
        } finally { key.fill(0) }
    }

}
