package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PeerStageStreamTest {
    @get:Rule val temp = TemporaryFolder()
    private val session = UUID.randomUUID()
    private val peer = ByteArray(32) { 9 }
    private fun denied(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected rejected transfer")
    }
    private fun grant(receipt: PrivateStageReceipt, stager: PrivateCopyStager): PeerReadGrant =
        requireNotNull(PeerReadGrant.issue(session,
            PeerReadGrant.Scope(receipt.operationId,receipt.evidence.bytes,receipt.evidence.sha256),peer,stager) { 100L })

    private fun lease(grant: PeerReadGrant, receipt: PrivateStageReceipt): PeerReadGrant.ReadLease {
        val token = requireNotNull(grant.takeToken())
        try {
            return requireNotNull(grant.redeem(session,
                PeerReadGrant.Scope(receipt.operationId,receipt.evidence.bytes,receipt.evidence.sha256),peer,token))
        } finally { token.fill(0) }
    }
    private fun stage(stager: PrivateCopyStager, data: ByteArray) =
        stager.stage(UUID.randomUUID(), { ByteArrayInputStream(data) }, data.size.toLong(), data.size.toLong())

    @Test fun streamsExactSnapshotOnceWithoutCheckpointMutation() {
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val data = ByteArray(140_000) { (it % 251).toByte() }
        val receipt = stage(stager,data)
        val checkpoint = stager.checkpoint(receipt.operationId)
        grant(receipt,stager).use { grant ->
            val lease = lease(grant,receipt)
            val output = ByteArrayOutputStream()
            stager.streamToPeer(receipt,lease,output)
            assertArrayEquals(data,output.toByteArray())
            assertFalse(lease.isActive())
            denied { stager.streamToPeer(receipt,lease,output) }
            assertArrayEquals(data,output.toByteArray())
        }
        assertEquals(checkpoint,stager.checkpoint(receipt.operationId))
        assertArrayEquals(data,Files.readAllBytes(root.resolve("${receipt.operationId}.stage")))
    }

    @Test fun differentReceiptCannotUseLease() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val first = stage(stager,"abc".toByteArray())
        val second = stage(stager,"abc".toByteArray())
        grant(first,stager).use { grant ->
            val lease = lease(grant,first)
            val output = ByteArrayOutputStream()
            denied { stager.streamToPeer(second,lease,output) }
            assertEquals(0,output.size())
            stager.streamToPeer(first,lease,output)
            assertArrayEquals("abc".toByteArray(),output.toByteArray())
        }
    }

    @Test fun identicalStageInDifferentWorkspaceCannotUseApprovedLease() {
        val approved = PrivateCopyStager(temp.newFolder().toPath())
        val wrong = PrivateCopyStager(temp.newFolder().toPath())
        val bytes = "abc".toByteArray()
        val receipt = stage(approved,bytes)
        val duplicate = wrong.stage(receipt.operationId,{ ByteArrayInputStream(bytes) },3,3)
        assertEquals(receipt,duplicate)
        grant(receipt,approved).use { grant ->
            val lease = lease(grant,receipt)
            val sink = ByteArrayOutputStream()
            denied { wrong.streamToPeer(duplicate,lease,sink) }
            assertFalse(lease.isActive())
            denied { approved.streamToPeer(receipt,lease,sink) }
            assertEquals(0,sink.size())
        }
        assertEquals(receipt,approved.revalidate(receipt.operationId))
        assertEquals(duplicate,wrong.revalidate(duplicate.operationId))
    }

    @Test fun tamperedStageFailsBeforeSendingAnyBytes() {
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stage(stager,"abc".toByteArray())
        Files.write(root.resolve("${receipt.operationId}.stage"),"xyz".toByteArray())
        grant(receipt,stager).use { grant ->
            val lease = lease(grant,receipt)
            val output = ByteArrayOutputStream()
            denied { stager.streamToPeer(receipt,lease,output) }
            assertEquals(0,output.size())
            assertFalse(lease.isActive())
        }
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(receipt.operationId)?.progress?.phase)
    }

    @Test fun revokedLeaseCannotReadOrWrite() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val receipt = stage(stager,"abc".toByteArray())
        grant(receipt,stager).use { grant ->
            val lease = lease(grant,receipt)
            grant.close()
            val output = ByteArrayOutputStream()
            denied { stager.streamToPeer(receipt,lease,output) }
            assertEquals(0,output.size())
        }
    }

    @Test fun revocationDuringSinkWriteStopsNextChunkAndClosesLease() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val receipt = stage(stager,ByteArray(150_000) { 1 })
        grant(receipt,stager).use { grant ->
            val lease = lease(grant,receipt)
            val output = object : OutputStream() {
                var count = 0
                override fun write(value: Int) = error("Unexpected single byte")
                override fun write(bytes: ByteArray, offset: Int, length: Int) {
                    count += length
                    grant.close()
                }
            }
            denied { stager.streamToPeer(receipt,lease,output) }
            assertEquals(65_536,output.count)
            assertFalse(lease.isActive())
            assertEquals(CopyPhase.VERIFIED,stager.checkpoint(receipt.operationId)?.progress?.phase)
        }
    }

    @Test fun failedSinkConsumesLeaseAndLeavesPrivateStageIntact() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val receipt = stage(stager,"abc".toByteArray())
        grant(receipt,stager).use { grant ->
            val lease = lease(grant,receipt)
            val output = object : OutputStream() {
                override fun write(value: Int) { throw IOException("Fixture sink failed") }
            }
            denied { stager.streamToPeer(receipt,lease,output) }
            assertFalse(lease.isActive())
            denied { stager.streamToPeer(receipt,lease,ByteArrayOutputStream()) }
        }
        assertEquals(receipt,stager.revalidate(receipt.operationId))
    }

    @Test fun emptySnapshotIsSupportedWithoutClosingCallerSink() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val receipt = stage(stager,ByteArray(0))
        grant(receipt,stager).use { grant ->
            val lease = lease(grant,receipt)
            val output = object : ByteArrayOutputStream() {
                var closed = false
                override fun close() { closed = true; super.close() }
            }
            stager.streamToPeer(receipt,lease,output)
            assertEquals(0,output.size())
            assertFalse(output.closed)
            assertFalse(lease.isActive())
        }
    }
}
