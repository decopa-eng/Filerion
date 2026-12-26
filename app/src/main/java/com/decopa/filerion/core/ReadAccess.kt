package com.decopa.filerion.core

/** Opaque scoped identifiers; display names and paths are not authority. */
data class Scope(val profile: String, val provider: String, val root: String) {
    init { require(listOf(profile, provider, root).all { it.isNotBlank() && it.length <= 256 }) }
}

data class ObjectRef(val scope: Scope, val id: String, val generation: Long) {
    init { require(id.isNotBlank() && id.length <= 512 && generation >= 0) }
}

enum class Capability { READ, UNSUPPORTED, UNKNOWN }
enum class Decision { ALLOW, DENY_SCOPE, DENY_STALE, DENY_EXPIRED, DENY_CAPABILITY, DENY_IDENTITY }

data class ReadGrant(val scope: Scope, val generation: Long, val expiresAtMillis: Long) {
    init { require(generation >= 0 && expiresAtMillis >= 0) }
}

/** Pure policy, no filesystem access. A provider must attest root membership and current identity. */
object ReadAccess {
    fun evaluate(
        requested: ObjectRef,
        observed: ObjectRef?,
        grant: ReadGrant,
        currentGrantGeneration: Long,
        nowMillis: Long,
        capability: Capability
    ): Decision {
        require(nowMillis >= 0 && currentGrantGeneration >= 0)
        if (requested.scope != grant.scope) return Decision.DENY_SCOPE
        if (grant.generation != currentGrantGeneration) return Decision.DENY_STALE
        if (nowMillis >= grant.expiresAtMillis) return Decision.DENY_EXPIRED
        if (capability != Capability.READ) return Decision.DENY_CAPABILITY
        if (observed == null || observed != requested) return Decision.DENY_IDENTITY
        return Decision.ALLOW
    }
}
