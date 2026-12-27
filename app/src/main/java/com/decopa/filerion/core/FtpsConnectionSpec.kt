package com.decopa.filerion.core

import java.util.Collections

/** Explicit AUTH TLS FTPS approval, never plaintext FTP or implicit FTPS.
 * No secrets or networking. Transport must authenticate control and data
 * sockets with platform trust and approved hostname, bind the data channel
 * to the control peer, enforce PBSZ 0 / PROT P and never fall back to PASV.
 * Remote paths are lexical only; server-side read-only containment required.
 */
internal class FtpsConnectionSpec private constructor(
    val host: String, val port: Int, val username: String, val root: List<String>
) {
    companion object {
        fun create(origin: String, account: String, folder: String): FtpsConnectionSpec? {
            val (host,port) = HttpsEndpoint.parseAuthority(origin,"ftps",21) ?: return null
            if (account.length !in 1..128 || account.any { it.code !in 33..126 } ||
                folder.length !in 1..8192 || !folder.startsWith('/') ||
                folder.toByteArray(Charsets.UTF_8).size>8192) return null
            val relative=folder.removePrefix("/").removeSuffix("/")
            if (folder!="/" && relative.isEmpty()) return null
            val parts=if (relative.isEmpty()) emptyList() else relative.split('/')
            if (parts.size>32 || parts.any { !component(it) }) return null
            return FtpsConnectionSpec(host,port,account,
                Collections.unmodifiableList(ArrayList(parts)))
        }

        private fun component(name: String): Boolean =
            DestinationNamePolicy.rejection(name)==null &&
                '%' !in java.text.Normalizer.normalize(name,java.text.Normalizer.Form.NFKC)
    }

    fun resource(relative: List<String>,directory: Boolean): String? {
        if (relative.size>32-root.size || (relative.isEmpty() && !directory) ||
            relative.any { !component(it) }) return null
        return ("/"+(root+relative).joinToString("/")).takeIf {
            it.toByteArray(Charsets.UTF_8).size<=8192
        }
    }

    override fun toString()="FtpsConnectionSpec(redacted)"
}
