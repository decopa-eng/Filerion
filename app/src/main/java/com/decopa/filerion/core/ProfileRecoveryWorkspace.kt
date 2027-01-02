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
                                        private val clock: () -> Long,
                                        private val epoch: SensitiveSessionEpoch,
                                        private val vaultKeys: VaultDeviceKeys?) {
    constructor(catalog: ProfileCatalog,clock: () -> Long) :
        this(catalog,clock,SensitiveSessionEpoch(),null)
    private data class Binding(val snapshot: ProfileCatalog.Snapshot,val broker: WorkspaceAccessBroker,
                               val epoch: SensitiveSessionEpoch.Token)
    @Volatile private var binding: Binding? = null
    private data class Owned(val path: Path,val stager: PrivateCopyStager)
    private val stores = HashMap<UUID,Owned>()
    private data class OwnedVault(val path: Path,val records: VaultDeviceRecordStore)
    private val vaults = HashMap<UUID,OwnedVault>()
    private fun current(owner: Binding) = binding === owner && epoch.current(owner.epoch)

    private fun reject(): Nothing = throw IOException("Profile recovery scope unavailable")
    fun readCatalog(): ProfileCatalog.Snapshot? {
        val token = epoch.capture() ?: reject()
        return catalog.read().also { if (!epoch.current(token)) reject() }
    }

    @Synchronized fun initialize(label: String): ProfileCatalog.Snapshot {
        val token = epoch.capture() ?: reject()
        lock()
        return catalog.initialize(label).also { if (!epoch.current(token)) reject() }
    }

    @Synchronized fun add(expected: ProfileCatalog.Snapshot,label: String): ProfileCatalog.Snapshot {
        val token = epoch.capture() ?: reject()
        lock()
        return catalog.add(expected,label).also { if (!epoch.current(token)) reject() }
    }

    @Synchronized fun activate(expected: ProfileCatalog.Snapshot,id: UUID): Boolean {
        lock()
        val token = epoch.capture() ?: return false
        if (catalog.read() != expected || expected.profiles.none { it.id == id }) return false
        val next = Binding(expected,WorkspaceAccessBroker(expected.profiles.map { it.id }.toSet(),clock),token)
        if (!next.broker.activate(id) || !epoch.current(token)) return false
        binding = next
        return current(next)
    }

    @Synchronized fun lock() {
        // Sever the entire binding without waiting on a provider callback
        // inside the old broker. In-flight work cannot use the retired binding.
        binding = null
    }

    fun beginAuthentication(): WorkspaceAccessBroker.Challenge? {
        val owner = binding ?: return null
        if (!current(owner)) return null
        return owner.broker.beginAuthentication()?.takeIf { current(owner) }
    }

    fun completeAuthentication(expected: WorkspaceAccessBroker.Challenge,authenticated: Boolean):
        WorkspaceAccessBroker.Session? {
        val owner = binding ?: return null
        if (!current(owner)) return null
        return owner.broker.completeAuthentication(expected,authenticated)?.takeIf { current(owner) }
    }

    private fun check(owner: Binding,session: WorkspaceAccessBroker.Session) {
        if (!current(owner) || owner.broker.checkSession(session) != WorkspaceAccessBroker.Decision.ALLOWED ||
            !current(owner)) reject()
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
            if (!current(owner)) reject()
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
            ?.takeIf { current(owner) }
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
        val stopped = { cancelled() || !current(owner) }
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
            cancelled() || !current(owner) ||
                owner.broker.checkSession(session) != WorkspaceAccessBroker.Decision.ALLOWED
        }
        if (location(owner,session) != owned.path || cancelled()) reject()
        return result
    }

    private fun vaultLocation(owner: Binding,session: WorkspaceAccessBroker.Session): Path {
        check(owner,session)
        return catalog.partition(owner.snapshot,session.profile,ProfileCatalog.Partition.VAULT)
            .resolve("device-records-v2").also { check(owner,session) }
    }

    private fun vaultStore(owner: Binding,session: WorkspaceAccessBroker.Session): OwnedVault {
        val path = vaultLocation(owner,session)
        val keys = vaultKeys ?: reject()
        val stored = synchronized(this) {
            if (!current(owner)) reject()
            val existing = vaults[session.profile]
            if (existing != null) {
                if (existing.path != path) reject()
                existing
            } else OwnedVault(path,VaultDeviceRecordStore(path,keys,session.profile))
                .also { vaults[session.profile] = it }
        }
        check(owner,session)
        return stored
    }

    /** Candidate only; trusted caller must verify the corresponding snapshot first.
     * A profile switch, timeout or global revoke retires the exact session. */
    fun provisionVaultKey(session: WorkspaceAccessBroker.Session,slot: VaultDeviceSlot,
                          dataKey: ByteArray,cancelled: () -> Boolean = { false }) {
        if (slot.profile != session.profile) reject()
        val owner = owner(session)
        val owned = vaultStore(owner,session)
        val stopped = { cancelled() || !current(owner) ||
            owner.broker.checkSession(session) != WorkspaceAccessBroker.Decision.ALLOWED }
        owned.records.provision(slot,dataKey,stopped)
        if (stopped() || vaultLocation(owner,session) != owned.path) throw StagedCopy.Cancelled()
    }

    /** No raw key returned. Trusted synchronous operation must not retain or
     * copy the key and must honor cancellation at its own I/O boundaries.
     * Already disclosed bytes cannot be retracted. */
    fun withVaultKey(session: WorkspaceAccessBroker.Session,slot: VaultDeviceSlot,
                     cancelled: () -> Boolean = { false },
                     use: (ByteArray, () -> Boolean) -> Unit) {
        if (slot.profile != session.profile) reject()
        val owner = owner(session)
        val owned = vaultStore(owner,session)
        val stopped = { cancelled() || !current(owner) ||
            owner.broker.checkSession(session) != WorkspaceAccessBroker.Decision.ALLOWED }
        val key = owned.records.open(slot,stopped)
        try {
            if (stopped()) throw StagedCopy.Cancelled()
            use(key,stopped)
            if (stopped() || vaultLocation(owner,session) != owned.path) throw StagedCopy.Cancelled()
        } finally { key.fill(0) }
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
