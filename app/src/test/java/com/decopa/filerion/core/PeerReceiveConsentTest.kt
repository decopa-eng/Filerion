package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PeerReceiveConsentTest {
    @get:Rule val temp = TemporaryFolder()
    private val session = UUID.randomUUID()
    private val peer = ByteArray(32) { 5 }
    private val scope = PeerReadGrant.Scope(UUID.randomUUID(),3,
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    private var time = 100L
    private fun approve(stager: PrivateCopyStager) = requireNotNull(PeerReceiveConsent.approve(session,scope,peer,stager) { time })
    private fun denied(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected peer receive denial")
    }
    private fun receive(consent: PeerReceiveConsent, stager: PrivateCopyStager) =
        consent.receive(session,scope,peer,stager) { consume ->
            consume({ ByteArrayInputStream("abc".toByteArray()) },{ false })
        }

    @Test fun approvedManifestReceivesOnlyOnceWithLocalOperationIdentity() {
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        approve(stager).use { consent ->
            val receipt = receive(consent,stager)
            assertNotEquals(scope.stageId,receipt.operationId)
            assertEquals(StagedCopyEvidence(scope.bytes,scope.sha256),receipt.evidence)
            assertEquals(CopyPhase.VERIFIED,stager.checkpoint(receipt.operationId)?.progress?.phase)
            assertArrayEquals("abc".toByteArray(),Files.readAllBytes(root.resolve("${receipt.operationId}.stage")))
            assertFalse(Files.exists(root.resolve("${receipt.operationId}.published")))
            denied { receive(consent,stager) }
        }
    }

    @Test fun mismatchedSessionScopeAndChannelEachInvalidateApproval() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val variants = listOf(
            Triple(UUID.randomUUID(),scope,peer),
            Triple(session,scope.copy(stageId=UUID.randomUUID()),peer),
            Triple(session,scope.copy(bytes=4),peer),
            Triple(session,scope.copy(sha256="a".repeat(64)),peer),
            Triple(session,scope,ByteArray(32)))
        for ((sid,manifest,fingerprint) in variants) {
            approve(stager).use { consent ->
                denied { consent.receive(sid,manifest,fingerprint,stager) { fail("Must not open") } }
                denied { receive(consent,stager) }
            }
        }
    }

    @Test fun expiredRevokedAndRolledBackApprovalsNeverOpenSource() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        approve(stager).use { consent ->
            time += PeerReadGrant.LIFETIME_NANOS
            denied { consent.receive(session,scope,peer,stager) { fail("Must not open") } }
        }
        approve(stager).use { consent ->
            consent.close()
            denied { receive(consent,stager) }
        }
        approve(stager).use { consent ->
            time--
            denied { consent.receive(session,scope,peer,stager) { fail("Must not open") } }
        }
    }

    @Test fun revocationAfterBodyPreventsVerifiedAndReplay() {
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        approve(stager).use { consent ->
            denied {
                consent.receive(session,scope,peer,stager) { consume ->
                    consume({ ByteArrayInputStream("abc".toByteArray()) },{ false })
                    consent.close()
                }
            }
            denied { receive(consent,stager) }
        }
        val stage = Files.list(root).use { paths ->
            paths.filter { it.fileName.toString().endsWith(".stage") }.findFirst().orElseThrow()
        }
        val id = UUID.fromString(stage.fileName.toString().removeSuffix(".stage"))
        assertEquals(CopyPhase.CANCELLED,stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun digestMismatchAndSourceFailureConsumeApproval() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        approve(stager).use { consent ->
            denied {
                consent.receive(session,scope,peer,stager) { consume ->
                    consume({ ByteArrayInputStream("xyz".toByteArray()) },{ false })
                }
            }
            denied { receive(consent,stager) }
        }
        approve(stager).use { consent ->
            denied { consent.receive(session,scope,peer,stager) { throw IOException("Fixture transport") } }
            denied { receive(consent,stager) }
        }
    }

    @Test fun invalidManifestAndFingerprintRejectedAndDescriptionRedacted() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        assertNull(PeerReceiveConsent.approve(session,scope.copy(bytes=-1),peer,stager))
        assertNull(PeerReceiveConsent.approve(session,scope.copy(bytes=PeerReadGrant.MAX_BYTES+1),peer,stager))
        assertNull(PeerReceiveConsent.approve(session,scope.copy(sha256="invalid"),peer,stager))
        assertNull(PeerReceiveConsent.approve(session,scope,ByteArray(31),stager))
        approve(stager).use { consent ->
            assertEquals("PeerReceiveConsent(redacted)",consent.toString())
        }
    }

    @Test fun issuanceClockFailureAndReentrantSamplingNeverAuthorizeReceive() {
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        assertNull(PeerReceiveConsent.approve(session,scope,peer,stager) { error("fixture clock") })
        lateinit var consent: PeerReceiveConsent
        var reenter = false
        consent = requireNotNull(PeerReceiveConsent.approve(session,scope,peer,stager) {
            if (reenter) assertTrue(consent.transportCancelled())
            time
        })
        consent.use {
            reenter = true
            denied { consent.receive(session,scope,peer,stager) { fail("Must not open") } }
            reenter = false
            assertTrue(consent.transportCancelled())
            denied { receive(consent,stager) }
        }
        assertEquals(0L,Files.list(root).use { it.count() })
    }

    @Test fun closeDuringClaimClockSampleNeverOpensSource() {
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        lateinit var consent: PeerReceiveConsent
        var revoke = false
        consent = requireNotNull(PeerReceiveConsent.approve(session,scope,peer,stager) {
            if (revoke) consent.close()
            time
        })
        consent.use {
            revoke = true
            // Even a zero-valued fingerprint cannot match a cleared peer buffer.
            denied { consent.receive(session,scope,ByteArray(32),stager) { fail("Must not open") } }
            revoke = false
            assertTrue(consent.transportCancelled())
            denied { receive(consent,stager) }
        }
        assertEquals(0L,Files.list(root).use { it.count() })
    }

    @Test fun alreadyCancelledReceiveDoesNotCreateJournalOrOpenSource() {
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        approve(stager).use { consent ->
            denied {
                consent.receive(session,scope,peer,stager,cancelled={ true }) {
                    fail("Must not open")
                }
            }
            denied { receive(consent,stager) }
        }
        assertEquals(0L,Files.list(root).use { it.count() })
    }

    @Test fun wrongPrivateTargetConsumesApprovalWithoutCreatingAnyStage() {
        val approvedRoot = temp.newFolder().toPath()
        val wrongRoot = temp.newFolder().toPath()
        val approved = PrivateCopyStager(approvedRoot)
        val wrong = PrivateCopyStager(wrongRoot)
        approve(approved).use { consent ->
            denied { consent.receive(session,scope,peer,wrong) { fail("Must not open") } }
            denied { receive(consent,approved) }
        }
        assertEquals(0L,Files.list(approvedRoot).use { it.count() })
        assertEquals(0L,Files.list(wrongRoot).use { it.count() })
    }

    @Test fun senderAndReceiverRoundTripThroughSyntheticMemoryChannel() {
        val source = PrivateCopyStager(temp.newFolder().toPath())
        val target = PrivateCopyStager(temp.newFolder().toPath())
        val data = ByteArray(140_000) { (it % 251).toByte() }
        val original = source.stage(UUID.randomUUID(),{ ByteArrayInputStream(data) },
            data.size.toLong(),data.size.toLong())
        val manifest = PeerReadGrant.Scope(original.operationId,original.evidence.bytes,original.evidence.sha256)
        val receiver = requireNotNull(PeerReceiveConsent.approve(session,manifest,peer,target) { time })
        val sender = requireNotNull(PeerReadGrant.issue(session,manifest,peer,source) { time })
        receiver.use { consent ->
            sender.use { grant ->
                val token = requireNotNull(grant.takeToken())
                val lease = try { requireNotNull(grant.redeem(session,manifest,peer,token)) }
                    finally { token.fill(0) }
                val wire = ByteArrayOutputStream()
                source.streamToPeer(original,lease,wire)
                val received = consent.receive(session,manifest,peer,target) { consume ->
                    consume({ ByteArrayInputStream(wire.toByteArray()) },{ false })
                }
                assertEquals(original.evidence,received.evidence)
                assertNotEquals(original.operationId,received.operationId)
                assertEquals(original,source.revalidate(original.operationId))
                assertEquals(received,target.revalidate(received.operationId))
            }
        }
    }
}
