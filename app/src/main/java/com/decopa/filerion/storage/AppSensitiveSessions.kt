package com.decopa.filerion.storage

import android.content.Context
import com.decopa.filerion.core.SensitiveSessionEpoch

/** Main-thread screen registration and revocation; workers observe only epoch.
 * Manual Explorer lock retires current profile authority and sensitive screens.
 * Does not retract material previously sent outside the process. */
internal object AppSensitiveSessions {
    val epoch = SensitiveSessionEpoch()
    private val listeners = LinkedHashSet<() -> Unit>()
    /** Secondary-screen recreation must respect persisted Explorer lock. */
    fun canEnter(context: Context): Boolean {
        if (epoch.blocked()) return false
        val locked = try {
            context.getSharedPreferences("explorer_lock_v1",Context.MODE_PRIVATE)
                .getBoolean("locked",false)
        } catch (_: RuntimeException) { true }
        if (locked) revoke()
        return !epoch.blocked()
    }
    fun unlockAfterCredential() { epoch.unblock() }
    fun add(listener: () -> Unit) { listeners.add(listener) }
    fun remove(listener: () -> Unit) { listeners.remove(listener) }
    fun revoke() {
        epoch.block()
        for (listener in listeners.toList()) {
            try { listener() } catch (_: RuntimeException) {
                // Other registered screens must still be revoked.
            }
        }
    }
}
