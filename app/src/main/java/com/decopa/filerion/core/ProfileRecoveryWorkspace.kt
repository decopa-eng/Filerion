package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream
import java.nio.file.Path
import java.util.UUID

/**
 * Process-owned adapter for new profile-private recovery data.
 * Trusted catalog/authentication/provider callers only. No legacy migration,
 * external publication, path/stream escape, or implicit active profile restore.
 * A lock/switch invalidates admission even during a long source read.
 * Retained partial or verified bytes stay in their original private partition.
 */
internal class ProfileRecoveryWorkspace(private val catalog: ProfileCatalog,
                                        private val clock: () -> Long) {
    private data class Binding(val snapshot: ProfileCatalog.Snapshot,val broker: WorkspaceAccessBroker)
    @Volatile private var binding: Binding? = null
    private data class Owned(val path: Path,val stager: PrivateCopyStager)
    private val stores = HashMap<UUID,Owned>()

    private fun reject(): Nothing = throw IOException("Profile recovery scope unavailable")
    fun readCatalog(): ProfileCatalog.Snapshot? = catalog.read()

    @Synchronized fun initialize(label: String): ProfileCatalog.Snapshot {
        lock()
        return catalog.initialize(label)
    }

    @Synchronized fun add(expected: ProfileCatalog.Snapshot,label: String): ProfileCatalog.Snapshot {
        lock()
        return catalog.add(expected,label)
    }

    @Synchronized fun activate(expected: ProfileCatalog.Snapshot,id: UUID): Boolean {
        lock()
        if (catalog.read() != expected || expected.profiles.none { it.id == id }) return false
        val next = Binding(expected,WorkspaceAccessBroker(expected.profiles.map { it.id }.toSet(),clock))
        if (!next.broker.activate(id)) return false
        binding = next
        return true
    }

    @Synchronized fun lock() {
        // Sever the entire binding without waiting on a provider callback
        // inside the old broker. In-flight work cannot use the retired binding.
        binding = null
    }

    fun beginAuthentication(): WorkspaceAccessBroker.Challenge? {
        val owner = binding ?: return null
        return owner.broker.beginAuthentication()?.takeIf { binding === owner }
    }

    fun completeAuthentication(expected: WorkspaceAccessBroker.Challenge,authenticated: Boolean):
        WorkspaceAccessBroker.Session? {
        val owner = binding ?: return null
        return owner.broker.completeAuthentication(expected,authenticated)?.takeIf { binding === owner }
    }

    private fun check(owner: Binding,session: WorkspaceAccessBroker.Session) {
        if (binding !== owner || owner.broker.checkSession(session) != WorkspaceAccessBroker.Decision.ALLOWED ||
            binding !== owner) reject()
    }

    private fun owner(session: WorkspaceAccessBroker.Session): Binding =
        (binding ?: reject()).also { check(it,session) }

    private fun location(owner: Binding,session: WorkspaceAccessBroker.Session): Path {
        check(owner,session)
        return catalog.partition(owner.snapshot,session.profile,ProfileCatalog.Partition.RECOVERY)
            .also { check(owner,session) }
    }

    private fun store(owner: Binding,session: WorkspaceAccessBroker.Session): Owned {
        val path = location(owner,session)
        // No broker calls under the owner monitor: provider observations can
        // reenter lock/switch without waiting on an inverse monitor order.
        val stored = synchronized(this) {
            if (binding !== owner) reject()
            val existing = stores[session.profile]
            if (existing != null) {
                if (existing.path != path) reject()
                existing
            } else {
                Owned(path,PrivateCopyStager(path)).also { stores[session.profile] = it }
            }
        }
        check(owner,session)
        return stored
    }

    /** Actual provider admission remains separate from profile authentication.
     * Only a scoped read may create a private recovery copy. */
    fun admitRead(session: WorkspaceAccessBroker.Session,scope: WorkspaceAccessBroker.Scope,
                  checkLive: () -> Boolean): WorkspaceAccessBroker.Grant? {
        if (scope.operation != WorkspaceAccessBroker.Operation.READ) return null
        val owner = owner(session)
        location(owner,session)
        return owner.broker.admit(session,scope,checkLive)
            ?.takeIf { binding === owner }
    }

    /** A late cleanup must not revoke a different profile or new grant. */
    fun revoke(grant: WorkspaceAccessBroker.Grant) {
        val current = binding ?: return
        current.broker.revoke(grant)
    }

    fun stage(session: WorkspaceAccessBroker.Session,grant: WorkspaceAccessBroker.Grant,
              scope: WorkspaceAccessBroker.Scope,id: UUID,expectedBytes: Long,
              checkLive: () -> Boolean,open: () -> InputStream,
              cancelled: () -> Boolean = { false }): PrivateStageReceipt {
        if (scope.operation != WorkspaceAccessBroker.Operation.READ || grant.session !== session ||
            expectedBytes < 0 || expectedBytes > ExportPolicy.MAX_BYTES) reject()
        val owner = owner(session)
        fun access() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
            check(owner,session)
            if (owner.broker.check(grant,session.profile,scope,checkLive) != WorkspaceAccessBroker.Decision.ALLOWED)
                reject()
            check(owner,session)
        }
        access()
        val owned = store(owner,session)
        val stopped = { cancelled() || binding !== owner }
        val receipt = owned.stager.stageScoped(id,expectedBytes,expectedBytes,stopped) { consume ->
            ScopedInputObservation.consume(::access,open) { scoped ->
                consume(scoped,cancelled)
            }
            if (location(owner,session) != owned.path) reject()
            access()
        }
        // If access is lost after a durable stage, suppress delivery rather
        // than delete it or claim rollback; recovery remains profile-owned.
        if (location(owner,session) != owned.path) reject()
        access()
        return receipt
    }

    /** Read only app-owned recovery metadata, never provider authority.
     * Caller must still check the same session before any UI delivery. */
    fun inventory(session: WorkspaceAccessBroker.Session,
                  cancelled: () -> Boolean = { false }): RecoveryInventory {
        val owner = owner(session)
        val owned = store(owner,session)
        val result = owned.stager.recoveryInventory {
            cancelled() || binding !== owner ||
                owner.broker.checkSession(session) != WorkspaceAccessBroker.Decision.ALLOWED
        }
        if (location(owner,session) != owned.path || cancelled()) reject()
        return result
    }

    /** Cheap current-session observation for adapter metadata/stream
     * boundaries; no catalog read or provider operation. */
    fun permitsSession(session: WorkspaceAccessBroker.Session): Boolean = try {
        owner(session)
        true
    } catch (_: IOException) { false }

    fun permitsDelivery(session: WorkspaceAccessBroker.Session): Boolean = try {
        val owner = owner(session)
        location(owner,session)
        true
    } catch (_: Exception) { false }
}
