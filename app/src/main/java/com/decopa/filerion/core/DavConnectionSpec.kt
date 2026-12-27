package com.decopa.filerion.core

import java.net.URI
import java.util.Collections

internal enum class DavAuthMode { ANONYMOUS, BASIC }

/** Connection form contract: distinct origin and raw folder path, explicit auth
 * mode, no secrets, DNS, persistence or implicit network activity.
 */
internal class DavConnectionSpec private constructor(
    internal val endpoint: HttpsEndpoint,
    val root: List<String>,
    val authMode: DavAuthMode,
    val rootUri: URI
) {
    companion object {
        fun create(origin: String, folder: String, authMode: DavAuthMode): DavConnectionSpec? {
            if (folder.length !in 1..8192 || !folder.startsWith('/')) return null
            val endpoint = HttpsEndpoint.parse(origin) ?: return null
            val relative = folder.removePrefix("/").removeSuffix("/")
            if (folder != "/" && relative.isEmpty()) return null
            val components = if (relative.isEmpty()) emptyList() else relative.split('/')
            if (components.size > 32) return null
            val root = Collections.unmodifiableList(ArrayList(components))
            val target = endpoint.resource(root,true) ?: return null
            return DavConnectionSpec(endpoint,root,authMode,target)
        }
    }

    override fun toString(): String = "DavConnectionSpec(redacted)"
}
