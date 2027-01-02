package com.decopa.filerion.storage

import com.decopa.filerion.core.SensitiveSessionEpoch

/** Main-thread screen registration and revocation; workers observe only epoch.
 * Manual Explorer lock retires current profile authority and sensitive screens.
 * Does not retract material previously sent outside the process. */
internal object AppSensitiveSessions {
    val epoch = SensitiveSessionEpoch()
    private val listeners = LinkedHashSet<() -> Unit>()
    fun add(listener: () -> Unit) { listeners.add(listener) }
    fun remove(listener: () -> Unit) { listeners.remove(listener) }
    fun revoke() {
        epoch.revoke()
        for (listener in listeners.toList()) {
            try { listener() } catch (_: RuntimeException) {
                // Other registered screens must still be revoked.
            }
        }
    }
}
