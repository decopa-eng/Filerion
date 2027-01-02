package com.decopa.filerion.core

import java.util.Collections
import java.util.Locale

/**
 * First SMB2/3 read-only approval boundary. Host, share, account and root are
 * separate fields; no UNC/DFS referral, administrative share or anonymous
 * fallback. Transport must independently enforce SMB3 encryption, signing,
 * authenticated session, and exact server/share scope; this spec alone is
 * not server identity verification or atomic remote containment.
 */
internal class SmbConnectionSpec private constructor(
    val host: String, val port: Int, val share: String,
    val domain: String, val username: String, val root: List<String>
) {
    companion object {
        private val account = Regex("[A-Za-z0-9_.@-]{1,128}")
        private val realm = Regex("[A-Za-z0-9_.-]{0,128}")
        private val forbiddenAccounts = setOf("guest","anonymous")
        private val reservedShares = setOf("IPC","PRINT","ADMIN")
        fun create(origin: String, share: String, domain: String, username: String,
                   folder: String): SmbConnectionSpec? {
            val (host,port)=HttpsEndpoint.parseAuthority(origin,"smb",445) ?: return null
            if(port!=445 || !account.matches(username) || !realm.matches(domain) ||
                username.substringBefore('@').lowercase(Locale.ROOT) in forbiddenAccounts ||
                !component(share) || share.length>80 || '$' in
                java.text.Normalizer.normalize(share,java.text.Normalizer.Form.NFKC) ||
                DestinationNamePolicy.key(share) in reservedShares ||
                folder.length !in 1..8192 || !folder.startsWith('/') ||
                folder.toByteArray(Charsets.UTF_8).size>8192) return null
            val relative=folder.removePrefix("/").removeSuffix("/")
            if(folder!="/" && relative.isEmpty()) return null
            val parts=if(relative.isEmpty()) emptyList() else relative.split('/')
            if(parts.size>32 || parts.any { !component(it) }) return null
            return SmbConnectionSpec(host,port,share,domain,username,
                Collections.unmodifiableList(ArrayList(parts)))
        }

        private fun component(name: String): Boolean =
            DestinationNamePolicy.rejection(name)==null &&
                '%' !in java.text.Normalizer.normalize(name,java.text.Normalizer.Form.NFKC)
    }

    /** Literal share-relative SMB path, not a UNC name or an ADS. */
    fun resource(relative: List<String>,directory: Boolean): String? {
        if(relative.size>32-root.size || (relative.isEmpty() && !directory) ||
            relative.any { !component(it) }) return null
        return (root+relative).joinToString("\\").takeIf {
            it.toByteArray(Charsets.UTF_8).size<=8192
        }
    }

    override fun toString()="SmbConnectionSpec(redacted)"
}

/** Continuity of the server-reported SMB negotiation GUID across connections
 * for one exact approved browser. NOT a trusted pin or independent peer
 * authentication: a malicious server can copy a GUID. Only the first sealed,
 * authenticated connection may establish the initial value. A changed or
 * missing observation permanently retires this session before reuse. */
internal class SmbServerContinuity : AutoCloseable {
    private var observed: java.util.UUID? = null
    private var retired = false

    @Synchronized fun current(): Boolean = !retired

    @Synchronized fun beforeAuthentication(guid: java.util.UUID?): Boolean {
        if (retired) return false
        if (guid == null || (guid.mostSignificantBits == 0L && guid.leastSignificantBits == 0L) ||
            (observed != null && observed != guid)) {
            close()
            return false
        }
        return true
    }

    @Synchronized fun authenticated(negotiated: java.util.UUID?, sealed: java.util.UUID?): Boolean {
        if (!beforeAuthentication(negotiated)) return false
        if (negotiated != sealed) {
            close()
            return false
        }
        observed = negotiated
        return true
    }

    @Synchronized override fun close() {
        retired = true
        observed = null
    }
    override fun toString() = "SmbServerContinuity(redacted)"
}
