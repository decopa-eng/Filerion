package com.decopa.filerion.core

import java.util.UUID

/**
 * Candidate in-memory app-local profile admission. The trusted caller must
 * supply IDs from its verified catalog, deliver only the matching platform
 * authentication result, and recheck actual provider grants/versions at use.
 * This is not an Android user boundary, persisted grant, key lease, or
 * authorization to perform an unconditioned mutation. No production caller
 * until the profile catalog, data partition and authentication UI are wired.
 */
internal class WorkspaceAccessBroker(profileIds: Set<UUID>,private val clock: () -> Long) {
    private val profiles = profileIds.toSet()
    init { require(profiles.size in 1..MAX_PROFILES) }

    enum class Operation { READ, DERIVE, SHARE }
    data class Scope(val authority: String,val root: String,val document: String,
                     val representation: String,val version: String?,val operation: Operation) {
        init {
            require(listOf(authority,root,document,representation).all {
                it.isNotBlank() && it.length <= 4096
            })
            require(version == null || (version.isNotBlank() && version.length <= 1024))
            // A derived object cannot claim a stable version from a display
            // name or timestamp alone; the adapter must qualify this value.
            require(operation != Operation.DERIVE || version != null)
        }
    }
    enum class Decision { ALLOWED, LOCKED, EXPIRED, STALE, WRONG_SCOPE, DENIED }
    class Challenge internal constructor(val profile: UUID,internal val start: Long)
    class Session internal constructor(val profile: UUID,internal val start: Long)
    class Grant internal constructor(val profile: UUID,val scope: Scope,internal val session: Session)

    private var active: UUID? = null
    private var challenge: Challenge? = null
    private var session: Session? = null
    private val grants = LinkedHashMap<Scope,Grant>()
    private var admissionEpoch = Any()

    private fun within(start: Long,limit: Long): Boolean {
        val now = clock()
        return start >= 0 && now >= start && now-start < limit
    }

    @Synchronized fun activate(profile: UUID): Boolean {
        // Even a failed switch clears the previously active authority.
        lock()
        active = null
        if (profile !in profiles) return false
        active = profile
        return true
    }

    @Synchronized fun lock() {
        challenge = null
        session = null
        grants.clear()
        admissionEpoch = Any()
    }

    @Synchronized fun beginAuthentication(): Challenge? {
        lock()
        val profile = active ?: return null
        val now = clock()
        if (now < 0) return null
        return Challenge(profile,now).also { challenge = it }
    }

    /** Trusted platform adapter only. A challenge is never an authorization.
     * A stale result must not consume or authorize a newer challenge. */
    @Synchronized fun completeAuthentication(expected: Challenge,authenticated: Boolean): Session? {
        if (challenge !== expected) return null
        challenge = null
        if (!authenticated || active != expected.profile || !within(expected.start,CHALLENGE_MS))
            return null
        val now = clock()
        if (now < expected.start) return null
        return Session(expected.profile,now).also { session = it }
    }

    private fun sessionDecision(expected: Session): Decision {
        if (active != expected.profile) return Decision.WRONG_SCOPE
        val current = session ?: return Decision.LOCKED
        if (current !== expected) return Decision.STALE
        if (!within(current.start,SESSION_MS)) {
            lock()
            return Decision.EXPIRED
        }
        return Decision.ALLOWED
    }

    /** For app-owned records, not a provider read grant. */
    @Synchronized fun checkSession(expected: Session): Decision = sessionDecision(expected)

    /** Explicit profile-to-exact-scope association by a trusted caller.
     * An OS grant alone does not create this association. No cached permission
     * result is returned as future authority. Callback may revoke/reenter. */
    @Synchronized fun admit(expected: Session,scope: Scope,checkLive: () -> Boolean): Grant? {
        if (sessionDecision(expected) != Decision.ALLOWED) return null
        if (scope !in grants && grants.size >= MAX_GRANTS) return null
        // Replacing an association invalidates its old token even on denial.
        grants.remove(scope)
        val admission = Any()
        admissionEpoch = admission
        val observed = try { checkLive() } catch (_: Exception) { false }
        if (!observed || sessionDecision(expected) != Decision.ALLOWED ||
            admissionEpoch !== admission || scope in grants || grants.size >= MAX_GRANTS)
            return null
        return Grant(expected.profile,scope,expected).also { grants[scope] = it }
    }

    @Synchronized fun revoke(scope: Scope) {
        admissionEpoch = Any()
        grants.remove(scope)
    }

    /** End only the exact association, never a replacement token. */
    @Synchronized fun revoke(grant: Grant) {
        if (grants[grant.scope] === grant) revoke(grant.scope)
    }

    /** Check the exact intended profile, scope, operation and session before
     * and after live observation. Observed denial invalidates the association
     * even if platform permission returns. No automatic grant restoration. */
    @Synchronized fun check(grant: Grant,profile: UUID,scope: Scope,
                            checkLive: () -> Boolean): Decision {
        if (profile != grant.profile || scope != grant.scope) return Decision.WRONG_SCOPE
        val initial = sessionDecision(grant.session)
        if (initial != Decision.ALLOWED) return initial
        if (grants[scope] !== grant) return Decision.STALE
        val observed = try { checkLive() } catch (_: Exception) { false }
        if (!observed) {
            if (grants[scope] === grant) revoke(scope)
            return Decision.DENIED
        }
        val after = sessionDecision(grant.session)
        if (after != Decision.ALLOWED) return after
        return if (grants[scope] === grant) Decision.ALLOWED else Decision.STALE
    }

    companion object {
        const val MAX_PROFILES = 32
        const val MAX_GRANTS = 64
        const val CHALLENGE_MS = 60_000L
        const val SESSION_MS = 300_000L
    }
}
