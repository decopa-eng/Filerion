package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class ProfileRecoveryWorkspaceTest {
    private val scope = WorkspaceAccessBroker.Scope("fixture","root","object","raw","v1",
        WorkspaceAccessBroker.Operation.READ)

    private fun denied(action: () -> Unit) {
        try { action(); fail("Unauthorized profile access") } catch (_: IOException) {}
    }

    private fun unlock(owner: ProfileRecoveryWorkspace,snapshot: ProfileCatalog.Snapshot,id: UUID):
        WorkspaceAccessBroker.Session {
        assertTrue(owner.activate(snapshot,id))
        return requireNotNull(owner.completeAuthentication(requireNotNull(owner.beginAuthentication()),true))
    }

    @Test fun realRecoveryCopiesArePartitionedAndOldSessionsCannotReadOrStage() {
        val root = Files.createTempDirectory("profile-recovery")
        try {
            val legacy = Files.createDirectory(root.resolve("verified-copy-v1"))
            Files.write(legacy.resolve("fixture"),byteArrayOf(9))
            val catalog = ProfileCatalog(root.resolve("profiles"))
            val owner = ProfileRecoveryWorkspace(catalog) { 100L }
            val snapshot = owner.add(owner.initialize("Same"),"Same")
            val a = snapshot.profiles.first().id
            val b = snapshot.profiles.last().id
            val id = UUID.randomUUID()
            val sessionA = unlock(owner,snapshot,a)
            val grantA = requireNotNull(owner.admitRead(sessionA,scope) { true })
            val receiptA = owner.stage(sessionA,grantA,scope,id,1,{ true },{ byteArrayOf(1).inputStream() })
            assertEquals(receiptA.evidence,owner.inventory(sessionA).candidates.single().checkpoint.evidence)
            val sessionB = unlock(owner,snapshot,b)
            assertFalse(owner.permitsSession(sessionA))
            assertTrue(owner.permitsSession(sessionB))
            assertFalse(owner.permitsDelivery(sessionA))
            denied { owner.inventory(sessionA) }
            denied { owner.stage(sessionB,grantA,scope,id,1,{ true },{ error("Old grant opened source") }) }
            assertTrue(owner.inventory(sessionB).candidates.isEmpty())
            val grantB = requireNotNull(owner.admitRead(sessionB,scope) { true })
            // Late cleanup from the old profile cannot revoke this grant.
            owner.revoke(grantA)
            val replacement = requireNotNull(owner.admitRead(sessionB,scope) { true })
            owner.revoke(grantB)
            val receiptB = owner.stage(sessionB,replacement,scope,id,1,{ true },{ byteArrayOf(2).inputStream() })
            assertNotEquals(receiptA.evidence,receiptB.evidence)
            val freshA = unlock(owner,snapshot,a)
            assertEquals(receiptA.evidence,owner.inventory(freshA).candidates.single().checkpoint.evidence)
            denied { owner.stage(freshA,grantA,scope,UUID.randomUUID(),1,{ true },{ error("Stale source opened") }) }
            assertArrayEquals(byteArrayOf(9),Files.readAllBytes(legacy.resolve("fixture")))
            owner.lock()
            assertFalse(owner.permitsDelivery(freshA))
            val reopened = ProfileRecoveryWorkspace(ProfileCatalog(root.resolve("profiles"))) { 100L }
            assertEquals(snapshot,reopened.readCatalog())
            assertNull(reopened.beginAuthentication())
            denied { reopened.inventory(freshA) }
            val freshB = unlock(reopened,snapshot,b)
            assertEquals(receiptB.evidence,reopened.inventory(freshB).candidates.single().checkpoint.evidence)
        } finally { root.toFile().deleteRecursively() }
    }

    @Test fun observedRevocationDuringActualReadPreventsVerifiedDeliveryAndPreservesOtherProfile() {
        val root = Files.createTempDirectory("profile-recovery")
        try {
            val catalog = ProfileCatalog(root.resolve("profiles"))
            val owner = ProfileRecoveryWorkspace(catalog) { 100L }
            val snapshot = owner.add(owner.initialize("A"),"B")
            val a = snapshot.profiles.first().id
            val b = snapshot.profiles.last().id
            val session = unlock(owner,snapshot,a)
            var live = true
            var opened = 0
            val grant = requireNotNull(owner.admitRead(session,scope) { live })
            val id = UUID.randomUUID()
            denied {
                owner.stage(session,grant,scope,id,3,{ live },{
                    opened++
                    object : ByteArrayInputStream(byteArrayOf(1,2,3)) {
                        override fun read(b: ByteArray,off: Int,len: Int): Int =
                            super.read(b,off,len).also { live = false }
                        override fun close() { live = true; super.close() }
                    }
                })
            }
            assertTrue(live)
            assertEquals(1,opened)
            denied { owner.stage(session,grant,scope,UUID.randomUUID(),3,{ live },{ error("Revoked grant opened") }) }
            assertTrue(owner.inventory(session).candidates.isEmpty())
            val fresh = requireNotNull(owner.admitRead(session,scope) { true })
            val interruptedId = UUID.randomUUID()
            denied {
                owner.stage(session,fresh,scope,interruptedId,3,{ true },{
                    object : ByteArrayInputStream(byteArrayOf(4,5,6)) {
                        override fun read(b: ByteArray,off: Int,len: Int): Int =
                            super.read(b,off,len).also { owner.lock() }
                    }
                })
            }
            assertFalse(owner.permitsDelivery(session))
            val other = unlock(owner,snapshot,b)
            assertTrue(owner.inventory(other).candidates.isEmpty())
            assertFalse(Files.exists(catalog.partition(snapshot,b,ProfileCatalog.Partition.RECOVERY).resolve("$id.stage")))
        } finally { root.toFile().deleteRecursively() }
    }
}
