package com.decopa.filerion.core

/** One process-local owner of the profile recovery screen. A rejected or
 * destroyed Activity must never clear a newer Activity's display authority.
 * No saved or restored lease. */
internal class ProfileScreenOwner {
    class Lease internal constructor()
    private val current = java.util.concurrent.atomic.AtomicReference<Lease?>(null)
    fun acquire(): Lease? {
        val lease = Lease()
        return if (current.compareAndSet(null,lease)) lease else null
    }
    fun owns(lease: Lease?): Boolean = lease != null && current.get() === lease
    fun release(lease: Lease) { current.compareAndSet(lease,null) }
}
