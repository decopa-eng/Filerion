package com.decopa.filerion.core

import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/** Unwired native public-client authorization-code/PKCE lifecycle.
 * Only static, previously admitted HTTPS configurations with RFC 9207
 * issuer support. No browser launch, redirect registration, token exchange,
 * account authentication, storage or network authority. */
internal class CloudAuthorization private constructor(
    private val scope: UUID,
    private val issuer: String,
    private val redirect: String,
    private val nowNanos: () -> Long,
    private val started: Long,
    private val admission: RemoteSessionAdmission,
    private var verifier: CharArray?,
    private var state: ByteArray?
) : AutoCloseable {
    class Request internal constructor(val state: String, val challenge: String) {
        val method: String get() = "S256"
    }

    /** A short-lived one-shot handoff to a future trusted token adapter.
     * No credentials in toString. Borrowed arrays are erased after use;
     * caller must not retain copies. JVM strings cannot be erased. */
    class Exchange internal constructor(val scope: UUID, val issuer: String,
                   val redirect: String, private var code: CharArray?,
                   private var verifier: CharArray?, private val nowNanos: () -> Long,
                   private val started: Long,
                   private val admission: RemoteSessionAdmission) : AutoCloseable {
        @Synchronized
        fun <T> useOnce(action: (CharArray,CharArray) -> T): T {
            fun check() {
                val age = try { nowNanos() - started } catch (_: Exception) { -1L }
                if (age < 0 || age >= MAX_AGE_NANOS || !admission.permitted()) {
                    close()
                    rejected()
                }
            }
            check()
            val c = code ?: rejected()
            val v = verifier ?: rejected()
            code = null
            verifier = null
            try {
                val result = action(c,v)
                // A future adapter must discard any token produced by a
                // cancelled/failed exchange; no token store exists here.
                check()
                return result
            } finally {
                c.fill('\u0000'); v.fill('\u0000')
                admission.retire()
            }
        }
        @Synchronized override fun close() {
            admission.retire()
            code?.fill('\u0000')
            verifier?.fill('\u0000')
            code = null
            verifier = null
        }
    }

    private var issued = false

    /** Expose only the state and S256 challenge, exactly once. */
    @Synchronized
    fun request(): Request {
        if (issued || expired() || !admission.permitted() || verifier == null || state == null) {
            close()
            rejected()
        }
        issued = true
        val ascii = ByteArray(verifier!!.size) { verifier!![it].code.toByte() }
        try {
            return Request(String(state!!,Charsets.US_ASCII),
                base64(MessageDigest.getInstance("SHA-256").digest(ascii)))
        } finally { ascii.fill(0) }
    }

    /** Any callback attempt is terminal, including rejection. Exact raw
     * redirect base, bounded query, unique parameters, scope and issuer.
     * No implicit fallback for providers without issuer identification. */
    @Synchronized
    fun accept(expectedScope: UUID, callback: String): Exchange {
        try {
            if (!issued || expired() || !admission.permitted() || expectedScope != scope ||
                verifier == null || state == null || callback.length > 16384) rejected()
            val uri = URI(callback)
            if (uri.rawFragment != null || callback.substringBefore('?') != redirect) rejected()
            val fields = LinkedHashMap<String,String>()
            val query = uri.rawQuery ?: rejected()
            for (part in query.split('&',limit=9)) {
                val equals = part.indexOf('=')
                if (equals <= 0) rejected()
                val key = form(part.substring(0,equals))
                val value = form(part.substring(equals+1))
                if (key !in setOf("state","iss","code","error","error_description","error_uri") ||
                    fields.put(key,value) != null) rejected()
            }
            val responseState = fields["state"] ?: rejected()
            if (!MessageDigest.isEqual(state!!,responseState.toByteArray(Charsets.US_ASCII)) ||
                fields["iss"] != issuer || fields.containsKey("error") ||
                fields.keys != setOf("state","iss","code")) rejected()
            val code = fields["code"] ?: rejected()
            if (code.isBlank() || code.length > 4096) rejected()
            val owned = verifier ?: rejected()
            if (expired() || !admission.permitted()) rejected()
            val exchange = Exchange(scope,issuer,redirect,code.toCharArray(),owned,nowNanos,started,admission)
            verifier = null
            return exchange
        } catch (_: Exception) {
            admission.retire()
            rejected()
        } finally { clearSecrets() }
    }

    private fun expired(): Boolean {
        val age = try { nowNanos() - started } catch (_: Exception) { -1L }
        return age < 0 || age >= MAX_AGE_NANOS
    }

    @Synchronized override fun close() {
        admission.retire()
        clearSecrets()
    }

    private fun clearSecrets() {
        verifier?.fill('\u0000')
        state?.fill(0)
        verifier = null
        state = null
    }

    companion object {
        private const val MAX_AGE_NANOS = 300_000_000_000L
        private fun rejected(): Nothing = throw IOException("Authorization unavailable")
        private fun base64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        private fun https(value: String): Boolean = try {
            val uri = URI(value)
            value.length <= 2048 && value.all { it.code in 33..126 } &&
                uri.scheme == "https" && uri.host != null && uri.rawUserInfo == null &&
                uri.port == -1 && uri.rawQuery == null && uri.rawFragment == null &&
                uri.rawPath.isNotEmpty() && uri.rawPath.startsWith('/') &&
                '%' !in uri.rawPath && uri.normalize() == uri
        } catch (_: Exception) { false }

        private fun form(value: String): String {
            val decoded = URLDecoder.decode(value,"UTF-8")
            if (decoded.length > 4096 || decoded.any { it.code !in 32..126 }) rejected()
            return decoded
        }

        fun start(scope: UUID, issuer: String, redirect: String,
                  live: () -> Boolean = { true },
                  nowNanos: () -> Long = System::nanoTime): CloudAuthorization {
            require(https(issuer) && https(redirect) && issuer != redirect)
            // Default only for controlled fixtures. Actual provider adapters
            // must capture exact account/profile and authority generation.
            val admission = RemoteSessionAdmission(live)
            if (!admission.permitted()) rejected()
            val random = SecureRandom()
            val seed = ByteArray(32)
            try {
                random.nextBytes(seed)
                val verifier = base64(seed).toCharArray()
                try {
                    random.nextBytes(seed)
                    return CloudAuthorization(scope,issuer,redirect,nowNanos,nowNanos(),
                        admission,verifier,base64(seed).toByteArray(Charsets.US_ASCII))
                } catch (failure: Exception) {
                    verifier.fill('\u0000')
                    throw failure
                }
            } finally { seed.fill(0) }
        }
    }
}
