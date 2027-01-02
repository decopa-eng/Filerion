package com.decopa.filerion.core

import java.io.IOException
import java.security.GeneralSecurityException
import java.util.UUID
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProfileVaultKeyOwnershipTest {
    @get:Rule val temp = TemporaryFolder()
    private class Keys : VaultDeviceKeyStore {
        val entries = HashMap<VaultDeviceSlot,SecretKey>()
        var lookups = 0
        override fun createUnused(slot: VaultDeviceSlot) {
            if (entries.containsKey(slot)) throw GeneralSecurityException()
            entries[slot] = SecretKeySpec(ByteArray(32) { 7 },"AES")
        }
        override fun existing(slot: VaultDeviceSlot): SecretKey? {
            lookups++
            return entries[slot]
        }
    }
    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected access") }
        catch (_: GeneralSecurityException) {}
        catch (_: IOException) {}
    }

    @Test fun profileSlotBindsAliasRecordAndAuthenticatedContext() {
        val backend = Keys()
        val keys = VaultDeviceKeys(backend)
        val a = VaultDeviceSlot(UUID.randomUUID(),1,UUID.randomUUID(),UUID.randomUUID())
        val b = a.copy(profile=UUID.randomUUID())
        val old = a.copy(profile=null)
        val data = ByteArray(32) { 4 }
        val record = keys.createRecord(a,data)
        assertEquals(VaultDeviceRecord.SIZE+16,record.encode().size)
        assertEquals(a,VaultDeviceRecord.decode(record.encode())!!.slot)
        assertNotEquals(a.alias,b.alias)
        assertNotEquals(a.alias,old.alias)
        backend.entries[b] = backend.entries.getValue(a)
        backend.entries[old] = backend.entries.getValue(a)
        denied { keys.openRecord(b,record.encode()) }
        denied { keys.openRecord(b,VaultDeviceRecord.create(b,record.envelope()).encode()) }
        denied { keys.openRecord(old,VaultDeviceRecord.create(old,record.envelope()).encode()) }
        val legacy = VaultDeviceRecordStore(temp.root.toPath(),keys)
        val before = backend.lookups
        denied { legacy.open(a) }
        assertEquals(before,backend.lookups)
        keys.openRecord(a,record.encode()).also { assertArrayEquals(data,it); it.fill(0) }
        data.fill(0)
    }

    @Test fun profileSwitchGlobalRevokeAndTimeoutRetireKeyAccessAndClearBuffer() {
        var now = 0L
        val epoch = SensitiveSessionEpoch()
        val backend = Keys()
        val workspace = ProfileRecoveryWorkspace(ProfileCatalog(temp.root.toPath().resolve("profiles")),
            { now },epoch,VaultDeviceKeys(backend))
        val first = workspace.initialize("first")
        val both = workspace.add(first,"second")
        val a = both.profiles[0].id
        val b = both.profiles[1].id
        fun login(id: UUID): WorkspaceAccessBroker.Session {
            assertTrue(workspace.activate(both,id))
            return workspace.completeAuthentication(workspace.beginAuthentication()!!,true)!!
        }
        val slot = VaultDeviceSlot(UUID.randomUUID(),1,UUID.randomUUID(),a)
        val data = ByteArray(32) { 22 }
        val sa = login(a)
        workspace.provisionVaultKey(sa,slot,data)
        var leaked: ByteArray? = null
        try {
            workspace.withVaultKey(sa,slot) { key, stopped ->
                assertArrayEquals(data,key)
                leaked = key
                epoch.revoke()
                assertTrue(stopped())
            }
            fail("Revoked operation returned success")
        } catch (_: StagedCopy.Cancelled) {}
        assertTrue(leaked!!.all { it == 0.toByte() })
        denied { workspace.withVaultKey(sa,slot) { _,_ -> fail("stale") } }
        epoch.block()
        assertFalse(workspace.activate(both,b))
        denied { workspace.readCatalog() }
        assertNull(workspace.beginAuthentication())
        epoch.revoke() // cannot reopen a blocked epoch
        assertFalse(workspace.activate(both,a))
        epoch.unblock()
        val sb = login(b)
        denied { workspace.withVaultKey(sb,slot) { _,_ -> fail("wrong profile") } }
        val fresh = login(a)
        denied { workspace.withVaultKey(sb,slot.copy(profile=b)) { _,_ -> fail("retired") } }
        workspace.withVaultKey(fresh,slot) { key,_ -> assertArrayEquals(data,key) }
        now += WorkspaceAccessBroker.SESSION_MS
        denied { workspace.withVaultKey(fresh,slot) { _,_ -> fail("expired") } }
        data.fill(0)
    }
}
