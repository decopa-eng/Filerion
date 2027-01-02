package com.decopa.filerion.core

/** Strict portable WebDAV form only. No credentials, account identity, trust
 * reference, bearer URL, profile authority, session token or automatic I/O.
 * The explicitly selected host/path can itself be private: show before sharing.
 * Decoding creates only an untrusted form, not a session or a trust decision. */
internal object DavPortableProfile {
    const val MAX_CHARS = 8704
    private const val HEADER = "FILERION-WEBDAV-PROFILE-1"

    fun origin(spec: DavConnectionSpec): String =
        "https://" + spec.endpoint.host + if (spec.endpoint.port == 443) "" else ":${spec.endpoint.port}"

    fun folder(spec: DavConnectionSpec): String = "/" + spec.root.joinToString("/")

    fun encode(spec: DavConnectionSpec): String =
        listOf(HEADER,"origin="+origin(spec),"root="+folder(spec),"auth="+spec.authMode.name).joinToString("\n")
            .also { require(it.length <= MAX_CHARS) }

    fun decode(value: String): DavConnectionSpec? {
        if (value.length !in 1..MAX_CHARS) return null
        val lines = value.split('\n',limit=5)
        if (lines.size != 4 || lines[0] != HEADER ||
            !lines[1].startsWith("origin=") || !lines[2].startsWith("root=") ||
            !lines[3].startsWith("auth=")) return null
        val mode = DavAuthMode.entries.firstOrNull { it.name == lines[3].removePrefix("auth=") }
            ?: return null
        val spec = DavConnectionSpec.create(lines[1].removePrefix("origin="),
            lines[2].removePrefix("root="),mode) ?: return null
        // Reject duplicate/unknown fields, normalization and noncanonical
        // encodings instead of silently changing the proposed connection.
        return spec.takeIf { encode(it) == value }
    }
}
