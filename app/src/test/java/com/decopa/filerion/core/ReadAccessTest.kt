package com.decopa.filerion.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadAccessTest {
    private val scope = Scope("profile", "local", "root")
    private val item = ObjectRef(scope, "id", 1)
    private val grant = ReadGrant(scope, 4, 100)
    private fun check(expected: Decision, requested: ObjectRef = item, observed: ObjectRef? = item,
                      current: Long = 4, now: Long = 99, capability: Capability = Capability.READ) {
        assertEquals(expected, ReadAccess.evaluate(requested, observed, grant, current, now, capability))
    }

    @Test fun validRead() = check(Decision.ALLOW)
    @Test fun foreignProfile() = check(Decision.DENY_SCOPE, requested = item.copy(scope = scope.copy(profile = "other")))
    @Test fun foreignRoot() = check(Decision.DENY_SCOPE, requested = item.copy(scope = scope.copy(root = "other")))
    @Test fun revokedGrant() = check(Decision.DENY_STALE, current = 5)
    @Test fun expiredGrant() = check(Decision.DENY_EXPIRED, now = 100)
    @Test fun unknownCapability() = check(Decision.DENY_CAPABILITY, capability = Capability.UNKNOWN)
    @Test fun missingIdentity() = check(Decision.DENY_IDENTITY, observed = null)
    @Test fun replacedObject() = check(Decision.DENY_IDENTITY, observed = item.copy(generation = 2))
}
