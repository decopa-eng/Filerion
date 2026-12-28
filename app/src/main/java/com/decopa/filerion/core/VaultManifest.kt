package com.decopa.filerion.core

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Internal snapshot identity, selected independently of untrusted ciphertext.
 * It does not establish latest-state freshness. Never automatically advance
 * a trusted pointer from a discovered snapshot. */
internal data class VaultManifestId(val vault: UUID, val generation: Long,
                                    val sequence: Long, val id: UUID) {
    init { require(generation > 0 && sequence > 0) }
}

/** Bounded encrypted manifest candidate. One current revision per object,
 * exact ciphertext digest and length, no plaintext name/path/hash. The
 * caller must authorize membership separately; a manifest is not proof that
 * its objects are available or fully authenticated at restore time.
 *
 * Uses JCA HMAC-SHA256 as a domain-separated PRF over a fixed label and
 * snapshot identity, producing an AES-256 key from an authorized random
 * 32-byte vault data key. AES-GCM uses provider-generated 96-bit IV and
 * 128-bit tag. One fresh snapshot UUID per publication, no automatic retry,
 * durable invocation budget or format admission yet. */
internal object VaultManifest {
    private const val MAGIC = 0x464C524D // FLRM
    private const val VERSION: Byte = 1
    private const val IV = 12
    private const val TAG = 16
    private const val ENTRY = 16 + 8 + 8 + 8 + 32
    internal const val MAX_ENTRIES = 4096
    private const val HEADER = 4 + 1 + 16 + 8 + 8 + 16
    private const val MAX_PLAIN = 4 + MAX_ENTRIES * ENTRY
    internal const val MAX_BYTES = HEADER + IV + MAX_PLAIN + TAG
    internal fun encodedSize(entries: Int): Int {
        require(entries in 0..MAX_ENTRIES)
        return HEADER + IV + 4 + entries * ENTRY + TAG
    }

    private val keyDomain = "FILERION/vault-manifest-key/v1".toByteArray(Charsets.US_ASCII)

    private fun rejected() = GeneralSecurityException("Vault manifest unavailable")
    private inline fun <T> checked(action: () -> T): T = try { action() }
    catch (_: GeneralSecurityException) { throw rejected() }
    catch (_: RuntimeException) { throw rejected() }

    private fun header(id: VaultManifestId) = ByteBuffer.allocate(HEADER)
        .putInt(MAGIC).put(VERSION)
        .putLong(id.vault.mostSignificantBits).putLong(id.vault.leastSignificantBits)
        .putLong(id.generation).putLong(id.sequence)
        .putLong(id.id.mostSignificantBits).putLong(id.id.leastSignificantBits).array()

    /** Structural preview only, never authenticated or a trusted latest pointer. */
    fun inspect(encoded: ByteArray): VaultManifestId = checked {
        if (encoded.size !in encodedSize(0)..MAX_BYTES ||
            (encoded.size - encodedSize(0)) % ENTRY != 0) throw rejected()
        val input = ByteBuffer.wrap(encoded)
        if (input.int != MAGIC || input.get() != VERSION) throw rejected()
        VaultManifestId(UUID(input.long, input.long), input.long, input.long,
            UUID(input.long, input.long))
    }

    private fun derived(dataKey: ByteArray, header: ByteArray): ByteArray {
        if (dataKey.size != 32) throw rejected()
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(dataKey, "HmacSHA256"))
        mac.update(keyDomain)
        return mac.doFinal(header)
    }

    private fun putUuid(out: ByteBuffer, id: UUID) {
        out.putLong(id.mostSignificantBits).putLong(id.leastSignificantBits)
    }

    private fun getUuid(input: ByteBuffer) = UUID(input.long, input.long)
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }

    private fun payload(id: VaultManifestId, entries: List<VaultStoredObject>): ByteArray {
        if (entries.size > MAX_ENTRIES) throw rejected()
        val ordered = entries.toList().sortedBy { it.context.objectId }
        if (ordered.size > MAX_ENTRIES) throw rejected()
        val out = ByteBuffer.allocate(4 + ordered.size * ENTRY).putInt(ordered.size)
        var prior: UUID? = null
        for (entry in ordered) {
            val ctx = entry.context
            if (ctx.vault != id.vault || ctx.generation != id.generation ||
                prior?.let { it >= ctx.objectId } == true) throw rejected()
            prior = ctx.objectId
            putUuid(out, ctx.objectId)
            out.putLong(ctx.revision).putLong(ctx.plaintextBytes).putLong(entry.ciphertextBytes)
            val hash = entry.evidence.sha256
            for (i in 0 until 32) out.put(hash.substring(i * 2, i * 2 + 2).toInt(16).toByte())
        }
        return out.array()
    }

    private fun parse(id: VaultManifestId, plain: ByteArray): List<VaultStoredObject> {
        if (plain.size !in 4..MAX_PLAIN) throw rejected()
        val input = ByteBuffer.wrap(plain)
        val count = input.int
        if (count !in 0..MAX_ENTRIES || input.remaining() != count * ENTRY) throw rejected()
        val entries = ArrayList<VaultStoredObject>(count)
        var prior: UUID? = null
        repeat(count) {
            val objectId = getUuid(input)
            if (prior?.let { it >= objectId } == true) throw rejected()
            prior = objectId
            val revision = input.long
            val length = input.long
            val cipherBytes = input.long
            val hash = ByteArray(32).also { input.get(it) }
            val context = VaultObjectContext(id.vault, id.generation, objectId, revision, length)
            entries.add(VaultStoredObject(context, StagedCopyEvidence(cipherBytes, hex(hash))))
        }
        return entries.toList()
    }

    fun seal(id: VaultManifestId, dataKey: ByteArray, entries: List<VaultStoredObject>): ByteArray = checked {
        val h = header(id)
        val key = derived(dataKey, h)
        try {
            val plain = payload(id, entries)
            try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
                val iv = cipher.iv
                if (iv == null || iv.size != IV) throw rejected()
                cipher.updateAAD(h)
                val sealed = cipher.doFinal(plain)
                if (sealed.size != plain.size + TAG) throw rejected()
                ByteBuffer.allocate(HEADER + IV + sealed.size).put(h).put(iv).put(sealed).array()
            } finally { plain.fill(0) }
        } finally { key.fill(0) }
    }

    fun open(expected: VaultManifestId, dataKey: ByteArray, encoded: ByteArray): List<VaultStoredObject> = checked {
        if (encoded.size !in (HEADER + IV + 4 + TAG)..MAX_BYTES) throw rejected()
        val snapshot = encoded.copyOf()
        val h = header(expected)
        if (!snapshot.copyOfRange(0, HEADER).contentEquals(h)) throw rejected()
        val key = derived(dataKey, h)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"),
                GCMParameterSpec(TAG * 8, snapshot, HEADER, IV))
            cipher.updateAAD(h)
            val plain = cipher.doFinal(snapshot, HEADER + IV, snapshot.size - HEADER - IV)
            try { parse(expected, plain) } finally { plain.fill(0) }
        } finally { key.fill(0) }
    }
}
