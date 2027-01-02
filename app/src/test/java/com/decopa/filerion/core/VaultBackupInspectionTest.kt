package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class VaultBackupInspectionTest {
    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected backup verification") }
        catch (e: IOException) { assertEquals("Vault backup inspection unavailable", e.message) }
    }

    /** Synthetic ciphertext, real authenticated manifest and recovery record.
     * This test deliberately does not claim object AEAD verification. */
    private fun fixture(run: (ByteArray, ByteArray, VaultStoredObject) -> Unit) {
        val vault = UUID.randomUUID()
        val id = VaultManifestId(vault, 1, 1, UUID.randomUUID())
        val recovery = VaultRecoveryId(vault, 1, UUID.randomUUID())
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        try {
            val ciphertext = ByteArray(65537) { it.toByte() }
            val hash = MessageDigest.getInstance("SHA-256").digest(ciphertext)
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            val entry = VaultStoredObject(VaultObjectContext(vault, 1, UUID.randomUUID(), 1, 7),
                StagedCopyEvidence(ciphertext.size.toLong(), hash))
            VaultRecovery.create(recovery,key).use { material ->
                val secret = material.takeSecret()
                try {
                    run(VaultBackup.prefix(material.record(),VaultManifest.seal(id,key,listOf(entry))) +
                        ciphertext, secret,entry)
                } finally { secret.fill(0) }
            }
        } finally { key.fill(0) }
    }

    @Test fun readOnlyInspectionAuthenticatesInventoryAndExactCiphertext() = fixture { bytes, secret, entry ->
        var observed = 0
        val p = VaultBackupInspection.inspect({
            object : ByteArrayInputStream(bytes) {
                override fun read(b: ByteArray, off: Int, len: Int): Int =
                    super.read(b,off,len).also { if (it > 0) observed += it }
            }
        })
        assertTrue(observed < bytes.size)
        val code = VaultRecoveryCode.encode(secret)
        val samples=mutableListOf<TransferProgress>()
        val result = VaultBackupInspection.verifyObserved(p,code,bytes.size.toLong()+100,
            { ByteArrayInputStream(bytes) },{ false },{ samples.add(it) })
        assertEquals(1,result.objects)
        assertEquals(bytes.size.toLong(),result.checkedBytes)
        assertEquals(7L,result.declaredPlaintextBytes)
        assertEquals(MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 255) },result.backupSha256)
        assertEquals(listOf(VaultBackupInspection.Member(entry.context.objectId,entry.context.revision,
            entry.context.plaintextBytes,entry.ciphertextBytes)),result.members)
        assertEquals(result,VaultBackupInspection.verify(p,VaultRecoveryCode.encode(secret),
            bytes.size.toLong(),{ object : ByteArrayInputStream(bytes) {
                override fun read(b: ByteArray,off: Int,len: Int): Int =
                    super.read(b,off,minOf(len,37))
            } }))
        assertEquals(observed.toLong(),samples.first().bytes)
        assertEquals(bytes.size.toLong(),samples.last().bytes)
        assertTrue(samples.all { it.pass==TransferPass.READBACK && it.total==bytes.size.toLong() })
        assertTrue(samples.zipWithNext().all { (a,b) -> a.bytes < b.bytes })
        assertTrue(code.all { it == '\u0000' })
    }

    @Test fun rejectsWrongCodeChangedPrefixPayloadBudgetAndCloseFailure() = fixture { bytes, secret, _ ->
        val p = VaultBackupInspection.inspect({ ByteArrayInputStream(bytes) })
        fun reject(raw: ByteArray, code: CharArray = VaultRecoveryCode.encode(secret),
                   limit: Long = bytes.size.toLong()+1, closeFails: Boolean = false) {
            denied { VaultBackupInspection.verify(p,code,limit,{
                object : ByteArrayInputStream(raw) {
                    override fun close() { if (closeFails) throw IOException("close failure") }
                }
            }) }
            assertTrue(code.all { it == '\u0000' })
        }
        reject(bytes,VaultRecoveryCode.encode(secret).also { it[0]=if (it[0]=='A') 'B' else 'A' })
        reject(bytes.copyOf().also { it[VaultBackup.HEADER_BYTES+VaultRecovery.RECORD_BYTES+55] =
            (it[VaultBackup.HEADER_BYTES+VaultRecovery.RECORD_BYTES+55].toInt() xor 1).toByte() })
        reject(bytes.copyOf().also { it[it.lastIndex]=(it.last().toInt() xor 1).toByte() })
        reject(bytes.copyOf(bytes.size-1))
        reject(bytes+byteArrayOf(0))
        reject(bytes,limit=bytes.size.toLong()-1)
        reject(bytes,closeFails=true)
        fun accessDenied(action: () -> Unit) {
            try { action(); fail("Expected access denial") }
            catch (e: SecurityException) {
                assertEquals("Vault backup access denied",e.message)
                assertNull(e.cause)
            }
        }
        accessDenied { VaultBackupInspection.inspect({ throw SecurityException("private provider detail") }) }
        val deniedCode = VaultRecoveryCode.encode(secret)
        var closed = false
        accessDenied {
            VaultBackupInspection.verify(p,deniedCode,bytes.size.toLong(),{
                object : ByteArrayInputStream(bytes) {
                    override fun close() {
                        closed = true
                        throw SecurityException("private peer detail")
                    }
                }
            })
        }
        assertTrue(closed)
        assertTrue(deniedCode.all { it == '\u0000' })
        val code=VaultRecoveryCode.encode(secret)
        try {
            VaultBackupInspection.verify(p,code,bytes.size.toLong(),{ error("Must not open") },{ true })
            fail("Expected cancellation")
        } catch (_: StagedCopy.Cancelled) { }
        assertTrue(code.all { it == '\u0000' })
    }

    @Test fun observedProgressRequiresAuthenticatedPrefixAndCanStopBeforeEof() = fixture { bytes, secret, _ ->
        val p = VaultBackupInspection.inspect({ ByteArrayInputStream(bytes) })
        val wrong = VaultRecoveryCode.encode(secret).also { it[0]=if (it[0]=='A') 'B' else 'A' }
        denied {
            VaultBackupInspection.verifyObserved(p,wrong,bytes.size.toLong(),
                { ByteArrayInputStream(bytes) },{ false },{ error("Unauthenticated progress") })
        }
        assertTrue(wrong.all { it == '\u0000' })
        val code=VaultRecoveryCode.encode(secret)
        var stopped=false
        var closed=false
        var eofRead=false
        try {
            VaultBackupInspection.verifyObserved(p,code,bytes.size.toLong(),{
                object : ByteArrayInputStream(bytes) {
                    override fun read(): Int { eofRead=true; return super.read() }
                    override fun close() { closed=true; super.close() }
                }
            },{ stopped },{ if (it.bytes==it.total) stopped=true })
            fail("Full byte count is not successful verification")
        } catch (_: StagedCopy.Cancelled) { }
        assertTrue(stopped)
        assertTrue(closed)
        assertFalse(eofRead)
        assertTrue(code.all { it == '\u0000' })
    }
    @Test fun scopedInspectionAndVerificationRefuseObservedGrantLossEvenIfRestored() = fixture { bytes, secret, _ ->
        var granted = true
        var opens = 0
        var closes = 0
        fun checkAccess() { if (!granted) throw SecurityException("Private provider detail") }
        fun stream(revokeAfter: Int = Int.MAX_VALUE): ByteArrayInputStream {
            opens++
            return object : ByteArrayInputStream(bytes) {
                override fun read(b: ByteArray,off: Int,len: Int): Int =
                    super.read(b,off,minOf(len,97)).also {
                        if (pos >= revokeAfter) granted = false
                    }
                override fun close() { closes++; granted = true; super.close() }
            }
        }
        fun expectDenial(action: () -> Unit) {
            try { action(); fail("Revoked observation accepted") }
            catch (e: SecurityException) {
                assertEquals("Vault backup access denied",e.message)
                assertNull(e.cause)
            }
        }
        val preview = VaultBackupInspection.inspectScoped(::checkAccess,{ stream() })
        expectDenial { VaultBackupInspection.inspectScoped(::checkAccess,{ stream(1) }) }
        assertTrue(granted)
        val code = VaultRecoveryCode.encode(secret)
        expectDenial {
            VaultBackupInspection.verifyScoped(preview,code,bytes.size.toLong(),::checkAccess,
                { stream(bytes.size-128) })
        }
        assertTrue(granted)
        assertTrue(code.all { it == '\u0000' })
        assertEquals(3,opens)
        assertEquals(opens,closes)
        granted = false
        val denied = VaultRecoveryCode.encode(secret)
        expectDenial {
            VaultBackupInspection.verifyScoped(preview,denied,bytes.size.toLong(),::checkAccess,{ stream() })
        }
        assertTrue(denied.all { it == '\u0000' })
        assertEquals(3,opens)
        granted = true
        val cancelled = VaultRecoveryCode.encode(secret)
        try {
            VaultBackupInspection.verifyScoped(preview,cancelled,bytes.size.toLong(),::checkAccess,
                { stream() },{ true })
            fail("Cancelled scope opened")
        } catch (_: StagedCopy.Cancelled) {}
        assertTrue(cancelled.all { it == '\u0000' })
        assertEquals(3,opens)
        val fresh = VaultRecoveryCode.encode(secret)
        assertEquals(bytes.size.toLong(),VaultBackupInspection.verifyScoped(preview,fresh,bytes.size.toLong(),
            ::checkAccess,{ stream() }).checkedBytes)
        assertEquals(4,closes)
        assertTrue(fresh.all { it == '\u0000' })
    }

}
