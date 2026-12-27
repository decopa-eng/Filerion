package com.decopa.filerion.core

import java.security.GeneralSecurityException
import java.security.MessageDigest

/** Lossless human-readable encoding for a random 256-bit recovery secret.
 * Eight groups of eight hex digits, separated by single ASCII hyphens.
 * Case-insensitive input, no whitespace normalization, no String of the secret.
 * This is encoding, not a password KDF or a separate authentication mechanism. */
internal object VaultRecoveryCode {
    internal const val LENGTH = 71
    private const val HEX = "0123456789ABCDEF"

    fun encode(secret: ByteArray): CharArray {
        require(secret.size == 32)
        val code = CharArray(LENGTH)
        var pos = 0
        for (i in secret.indices) {
            if (i != 0 && i % 4 == 0) code[pos++] = '-'
            val b = secret[i].toInt() and 255
            code[pos++] = HEX[b ushr 4]
            code[pos++] = HEX[b and 15]
        }
        return code
    }

    private fun digit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'A'..'F' -> c - 'A' + 10
        in 'a'..'f' -> c - 'a' + 10
        else -> -1
    }

    fun decode(code: CharArray): ByteArray? {
        if (code.size != LENGTH) return null
        val secret = ByteArray(32)
        var pos = 0
        var valid = false
        try {
            for (i in secret.indices) {
                if (i != 0 && i % 4 == 0 && code[pos++] != '-') return null
                val hi = digit(code[pos++])
                val lo = digit(code[pos++])
                if (hi < 0 || lo < 0) return null
                secret[i] = ((hi shl 4) or lo).toByte()
            }
            valid = true
            return secret
        } finally {
            if (!valid) secret.fill(0)
        }
    }
}

/** Foreground handoff state for a future authorized UI.
 * Record and secret are separate outputs. The code can be revealed once.
 * Confirmation requires the exact original encrypted record, supplied by
 * independent readback, and the re-entered recovery code. The UI must enforce
 * that independence, hide/clear the first display, and call close on exit.
 * No storage, clipboard, Android view, or backup durability claim.
 * A successful confirmation does not establish freshness or a complete backup. */
internal class VaultRecoveryHandoff private constructor(
    private val expected: VaultRecoveryId,
    private val material: VaultRecoveryMaterial
) : AutoCloseable {
    internal enum class State { READY, REVEALED, CONFIRMED, CLOSED }
    private var current = State.READY
    private var attempts = 0
    private val record = material.record()

    val state: State
        @Synchronized get() = current

    private fun rejected() = GeneralSecurityException("Vault recovery unavailable")

    @Synchronized
    fun encryptedRecord(): ByteArray {
        if (current != State.READY && current != State.REVEALED) throw rejected()
        return record.copyOf()
    }

    /** Caller owns the returned display buffer and must clear it after use.
     * This object no longer retains the raw secret after reveal. */
    @Synchronized
    fun reveal(): CharArray {
        if (current != State.READY) throw rejected()
        val secret = material.takeSecret()
        current = State.CLOSED
        try {
            val result = VaultRecoveryCode.encode(secret)
            current = State.REVEALED
            return result
        } finally {
            secret.fill(0)
            material.close()
        }
    }

    /** Consumes and clears the caller-owned re-entry buffer even on rejection.
     * A readback is not proof of persistence; no automatic export is performed.
     * Five failures end this handoff; they do not invalidate an exported secret. */
    @Synchronized
    fun confirm(readback: ByteArray, entered: CharArray): Boolean {
        try {
            if (current != State.REVEALED) return false
            attempts++
            if (attempts >= MAX_ATTEMPTS) current = State.CLOSED
            if (readback.size != record.size || !MessageDigest.isEqual(record, readback))
                return false
            val secret = VaultRecoveryCode.decode(entered) ?: return false
            try {
                val key = try {
                    // Authenticate the owned, byte-identical record, not a mutable
                    // caller array that could change after the comparison.
                    VaultRecovery.open(expected, record, secret)
                } catch (_: GeneralSecurityException) {
                    return false
                }
                key.fill(0)
                current = State.CONFIRMED
                return true
            } finally { secret.fill(0) }
        } finally { entered.fill('\u0000') }
    }

    @Synchronized
    override fun close() {
        material.close()
        current = State.CLOSED
    }

    override fun toString() = "VaultRecoveryHandoff(redacted)"

    companion object {
        private const val MAX_ATTEMPTS = 5
        fun create(expected: VaultRecoveryId, dataKey: ByteArray): VaultRecoveryHandoff {
            val material = VaultRecovery.create(expected, dataKey)
            try {
                return VaultRecoveryHandoff(expected, material)
            } catch (failure: RuntimeException) {
                material.close()
                throw failure
            }
        }
    }
}
