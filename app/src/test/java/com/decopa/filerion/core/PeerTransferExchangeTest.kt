package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PeerTransferExchangeTest {
    @get:Rule val temp = TemporaryFolder()
    private val session = UUID.randomUUID()
    private val peer = ByteArray(32) { 3 }
    private fun workspace() = PrivateCopyStager(temp.newFolder().toPath())
    private fun stage(stager: PrivateCopyStager, bytes: ByteArray) =
        stager.stage(UUID.randomUUID(),{ ByteArrayInputStream(bytes) },bytes.size.toLong(),bytes.size.toLong())
    private fun scope(receipt: PrivateStageReceipt) =
        PeerReadGrant.Scope(receipt.operationId,receipt.evidence.bytes,receipt.evidence.sha256)
    private fun offer(receipt: PrivateStageReceipt) =
        PeerTransferFrame.Message(PeerTransferFrame.Kind.OFFER,session,scope(receipt))
    private fun frame(offer: PeerTransferFrame.Message, kind: PeerTransferFrame.Kind) =
        requireNotNull(PeerTransferFrame.encode(offer.copy(kind=kind)))
    private fun approve(offer: PeerTransferFrame.Message, target: PrivateCopyStager) =
        requireNotNull(PeerReceiveConsent.approve(offer.session,offer.scope,peer,target))
    private fun grant(offer: PeerTransferFrame.Message, source: PrivateCopyStager) =
        requireNotNull(PeerReadGrant.issue(offer.session,offer.scope,peer,source))
    private fun denied(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected rejected exchange")
    }

    @Test fun actualDuplexStreamCompletesBothSidesWithBoundedPipe() {
        for (data in listOf(ByteArray(140_000) { (it % 251).toByte() },ByteArray(0))) {
            val source = workspace()
            val target = workspace()
            val original = stage(source,data)
            val offer = offer(original)
            val grant = grant(offer,source)
            val consent = approve(offer,target)
            val token = requireNotNull(grant.takeToken())
            val toReceiver = PipedInputStream(4096)
            val senderOut = PipedOutputStream(toReceiver)
            val toSender = PipedInputStream(4096)
            val receiverOut = PipedOutputStream(toSender)
            val sentProgress = mutableListOf<TransferProgress>()
            val receivedProgress = mutableListOf<TransferProgress>()
            val executor = Executors.newFixedThreadPool(2) { task ->
                Thread(task,"peer-fixture").apply { isDaemon = true }
            }
            try {
                val receiver = executor.submit<PrivateStageReceipt> {
                    PeerTransferExchange.receiveObserved(consent,peer,target,toReceiver,receiverOut,
                        { false }, { receivedProgress.add(it) })
                }
                val sender = executor.submit {
                    PeerTransferExchange.sendObserved(session,original,grant,token,peer,source,toSender,senderOut,
                        { false }, { sentProgress.add(it) })
                }
                sender.get(15,TimeUnit.SECONDS)
                val result = receiver.get(15,TimeUnit.SECONDS)
                assertEquals(original.evidence,result.evidence)
                val total = data.size.toLong()
                fun assertPass(samples: List<TransferProgress>, pass: TransferPass) {
                    assertTrue(samples.isNotEmpty())
                    assertEquals(0L,samples.first().bytes)
                    assertEquals(total,samples.last().bytes)
                    assertTrue(samples.all { it.pass == pass && it.total == total })
                    assertTrue(samples.zipWithNext().all { (a,b) -> a.bytes <= b.bytes })
                }
                assertPass(sentProgress,TransferPass.COPY)
                assertPass(receivedProgress.filter { it.pass == TransferPass.COPY },TransferPass.COPY)
                assertPass(receivedProgress.filter { it.pass == TransferPass.READBACK },TransferPass.READBACK)
                assertNotEquals(original.operationId,result.operationId)
                assertEquals(original,source.revalidate(original.operationId))
                assertEquals(result,target.revalidate(result.operationId))
                assertTrue(token.all { it == 0.toByte() })
            } finally {
                toReceiver.close(); senderOut.close(); toSender.close(); receiverOut.close()
                grant.close(); consent.close(); token.fill(0)
                executor.shutdownNow()
            }
        }
    }

    @Test fun wrongSourceCannotDiscloseEvenOfferMetadata() {
        val approved = workspace()
        val wrong = workspace()
        val bytes = "abc".toByteArray()
        val receipt = stage(approved,bytes)
        val duplicate = wrong.stage(receipt.operationId,{ ByteArrayInputStream(bytes) },3,3)
        assertEquals(receipt,duplicate)
        val offer = offer(receipt)
        val grant = grant(offer,approved)
        val token = requireNotNull(grant.takeToken())
        val output = ByteArrayOutputStream()
        denied {
            PeerTransferExchange.send(session,duplicate,grant,token,peer,wrong,
                ByteArrayInputStream(ByteArray(0)),output)
        }
        assertEquals(0,output.size())
        assertTrue(token.all { it == 0.toByte() })
        assertTrue(grant.transportCancelled())
        assertEquals(receipt,approved.revalidate(receipt.operationId))
    }

    @Test fun changedApprovedSnapshotDoesNotDiscloseOfferMetadata() {
        val root = temp.newFolder().toPath()
        val source = PrivateCopyStager(root)
        val receipt = stage(source,"abc".toByteArray())
        val offer = offer(receipt)
        java.nio.file.Files.write(root.resolve("${receipt.operationId}.stage"),"xyz".toByteArray())
        val grant = grant(offer,source)
        val token = requireNotNull(grant.takeToken())
        val output = ByteArrayOutputStream()
        denied {
            PeerTransferExchange.send(session,receipt,grant,token,peer,source,
                ByteArrayInputStream(frame(offer,PeerTransferFrame.Kind.READY)),output)
        }
        assertEquals(0,output.size())
        assertTrue(token.all { it == 0.toByte() })
        assertNull(grant.takeToken())
        assertEquals(CopyPhase.VERIFIED,source.checkpoint(receipt.operationId)?.progress?.phase)
    }

    @Test fun senderDoesNotSendBodyWithoutMatchingReady() {
        val source = workspace()
        val receipt = stage(source,"abc".toByteArray())
        val offer = offer(receipt)
        val grant = grant(offer,source)
        val token = requireNotNull(grant.takeToken())
        val output = ByteArrayOutputStream()
        val samples = mutableListOf<TransferProgress>()
        denied {
            PeerTransferExchange.sendObserved(session,receipt,grant,token,peer,source,
                ByteArrayInputStream(frame(offer,PeerTransferFrame.Kind.PRIVATE_VERIFIED)),output,
                { false }, { samples.add(it) })
        }
        assertTrue(samples.isEmpty())
        assertArrayEquals(frame(offer,PeerTransferFrame.Kind.OFFER),output.toByteArray())
        assertTrue(token.all { it == 0.toByte() })
    }

    @Test fun senderRejectsLostOrWrongVerificationReport() {
        val source = workspace()
        val receipt = stage(source,"abc".toByteArray())
        val offer = offer(receipt)
        for (report in listOf(ByteArray(0),frame(offer.copy(session=UUID.randomUUID()),PeerTransferFrame.Kind.PRIVATE_VERIFIED))) {
            val grant = grant(offer,source)
            val token = requireNotNull(grant.takeToken())
            val output = ByteArrayOutputStream()
            denied {
                PeerTransferExchange.send(session,receipt,grant,token,peer,source,
                    ByteArrayInputStream(frame(offer,PeerTransferFrame.Kind.READY)+report),output)
            }
            assertArrayEquals(frame(offer,PeerTransferFrame.Kind.OFFER)+"abc".toByteArray()+
                frame(offer,PeerTransferFrame.Kind.BODY_END),output.toByteArray())
            assertEquals(receipt,source.revalidate(receipt.operationId))
        }
    }

    @Test fun receiverRejectsMismatchBeforeReadyOrPrivateStage() {
        val source = workspace()
        val receipt = stage(source,"abc".toByteArray())
        val offer = offer(receipt)
        val target = workspace()
        val output = ByteArrayOutputStream()
        denied {
            PeerTransferExchange.receive(approve(offer,target),peer,target,
                ByteArrayInputStream(frame(offer.copy(session=UUID.randomUUID()),PeerTransferFrame.Kind.OFFER)),output)
        }
        assertEquals(0,output.size())
    }

    @Test fun unapprovedWorkspaceReceivesNeitherReadyNorBody() {
        val source = workspace()
        val offer = offer(stage(source,"abc".toByteArray()))
        val approved = workspace()
        val wrong = workspace()
        val output = ByteArrayOutputStream()
        val consent = approve(offer,approved)
        denied {
            PeerTransferExchange.receive(consent,peer,wrong,
                ByteArrayInputStream(frame(offer,PeerTransferFrame.Kind.OFFER)),output)
        }
        assertEquals(0,output.size())
        denied {
            PeerTransferExchange.receive(consent,peer,approved,
                ByteArrayInputStream(frame(offer,PeerTransferFrame.Kind.OFFER)),output)
        }
        assertEquals(0,output.size())
    }

    @Test fun insufficientPrivateQuotaNeverSendsReadyOrCreatesCheckpoint() {
        val source = workspace()
        val offer = offer(stage(source,"abc".toByteArray()))
        val root = temp.newFolder().toPath()
        val target = PrivateCopyStager(root,workspaceBytes=2)
        val output = ByteArrayOutputStream()
        val consent = approve(offer,target)
        denied {
            PeerTransferExchange.receive(consent,peer,target,
                ByteArrayInputStream(frame(offer,PeerTransferFrame.Kind.OFFER)),output)
        }
        assertEquals(0,output.size())
        assertEquals(0L,java.nio.file.Files.list(root).use { it.count() })
        denied {
            PeerTransferExchange.receive(consent,peer,target,
                ByteArrayInputStream(frame(offer,PeerTransferFrame.Kind.OFFER)),output)
        }
    }

    @Test fun receiverNeverAcknowledgesWrongDigestTruncatedOrExtraBody() {
        val source = workspace()
        val receipt = stage(source,"abc".toByteArray())
        val offer = offer(receipt)
        for (body in listOf("xyz","ab","abcd")) {
            val output = ByteArrayOutputStream()
            val target = workspace()
            denied {
                PeerTransferExchange.receive(approve(offer,target),peer,target,
                    ByteArrayInputStream(frame(offer,PeerTransferFrame.Kind.OFFER)+body.toByteArray()+
                        frame(offer,PeerTransferFrame.Kind.BODY_END)),output)
            }
            assertArrayEquals(frame(offer,PeerTransferFrame.Kind.READY),output.toByteArray())
        }
    }

    @Test fun receiverRequiresExactEndFrameBeforeAcknowledgement() {
        val source = workspace()
        val receipt = stage(source,"abc".toByteArray())
        val offer = offer(receipt)
        val output = ByteArrayOutputStream()
        val target = workspace()
        denied {
            PeerTransferExchange.receive(approve(offer,target),peer,target,
                ByteArrayInputStream(frame(offer,PeerTransferFrame.Kind.OFFER)+"abc".toByteArray()+
                    frame(offer,PeerTransferFrame.Kind.OFFER)),output)
        }
        assertArrayEquals(frame(offer,PeerTransferFrame.Kind.READY),output.toByteArray())
    }

    @Test fun cancellationBeforeOfferDoesNotExposeMetadataOrKeepToken() {
        val source = workspace()
        val receipt = stage(source,"abc".toByteArray())
        val offer = offer(receipt)
        val grant = grant(offer,source)
        val token = requireNotNull(grant.takeToken())
        val output = ByteArrayOutputStream()
        denied {
            PeerTransferExchange.send(session,receipt,grant,token,peer,source,
                ByteArrayInputStream(ByteArray(0)),output,cancelled={ true })
        }
        assertEquals(0,output.size())
        assertTrue(token.all { it == 0.toByte() })
    }

    @Test fun consentExpiryBeforeReadyDoesNotAdvertiseReadiness() {
        val source = workspace()
        val receipt = stage(source,"abc".toByteArray())
        val offer = offer(receipt)
        val target = workspace()
        var reads = 0
        val consent = requireNotNull(PeerReceiveConsent.approve(session,offer.scope,peer,target) {
            if (++reads >= 3) PeerReadGrant.LIFETIME_NANOS else 0L
        })
        val output = ByteArrayOutputStream()
        denied {
            PeerTransferExchange.receive(consent,peer,target,
                ByteArrayInputStream(frame(offer,PeerTransferFrame.Kind.OFFER)),output)
        }
        assertEquals(0,output.size())
    }

    @Test fun revocationWhileReadingEndFramePreventsAcknowledgement() {
        val source = workspace()
        val receipt = stage(source,"abc".toByteArray())
        val offer = offer(receipt)
        val target = workspace()
        val consent = approve(offer,target)
        val bytes = frame(offer,PeerTransferFrame.Kind.OFFER)+"abc".toByteArray()+
            frame(offer,PeerTransferFrame.Kind.BODY_END)
        val input = object : ByteArrayInputStream(bytes) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val readingEnd = available() <= PeerTransferFrame.SIZE
                val result = super.read(buffer,offset,length)
                if (readingEnd) consent.close()
                return result
            }
        }
        val output = ByteArrayOutputStream()
        denied { PeerTransferExchange.receive(consent,peer,target,input,output) }
        assertArrayEquals(frame(offer,PeerTransferFrame.Kind.READY),output.toByteArray())
    }

    @Test fun senderRejectsReportWhenOriginalGrantExpiresDuringAckRead() {
        val source = workspace()
        val receipt = stage(source,"abc".toByteArray())
        val offer = offer(receipt)
        var time = 0L
        val grant = requireNotNull(PeerReadGrant.issue(session,offer.scope,peer,source) { time })
        val token = requireNotNull(grant.takeToken())
        val input = object : ByteArrayInputStream(frame(offer,PeerTransferFrame.Kind.READY)+
            frame(offer,PeerTransferFrame.Kind.PRIVATE_VERIFIED)) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val readingReport = available() <= PeerTransferFrame.SIZE
                val result = super.read(buffer,offset,length)
                if (readingReport) time = PeerReadGrant.LIFETIME_NANOS
                return result
            }
        }
        denied {
            PeerTransferExchange.send(session,receipt,grant,token,peer,source,input,
                ByteArrayOutputStream(),nowNanos={ 0L })
        }
        assertEquals(receipt,source.revalidate(receipt.operationId))
        assertTrue(token.all { it == 0.toByte() })
    }

    @Test fun receiverRevocationAfterVerifiedCheckpointDoesNotReportSuccess() {
        val source = workspace()
        val receipt = stage(source,"abc".toByteArray())
        val offer = offer(receipt)
        val root = temp.newFolder().toPath()
        val target = PrivateCopyStager(root)
        val consent = approve(offer,target)
        val output = object : ByteArrayOutputStream() {
            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                if (size() >= PeerTransferFrame.SIZE) consent.close()
                super.write(bytes,offset,length)
            }
        }
        denied {
            PeerTransferExchange.receive(consent,peer,target,
                ByteArrayInputStream(frame(offer,PeerTransferFrame.Kind.OFFER)+"abc".toByteArray()+
                    frame(offer,PeerTransferFrame.Kind.BODY_END)),output)
        }
        val path = java.nio.file.Files.list(root).use { paths ->
            paths.filter { it.fileName.toString().endsWith(".stage") }.findFirst().orElseThrow()
        }
        val id = UUID.fromString(path.fileName.toString().removeSuffix(".stage"))
        assertEquals(CopyPhase.VERIFIED,target.checkpoint(id)?.progress?.phase)
        assertEquals(receipt.evidence,target.revalidate(id).evidence)
        // Already written bytes cannot be recalled; local success is not returned.
        assertEquals(PeerTransferFrame.SIZE*2,output.size())
    }

    @Test fun lostAcknowledgementDoesNotEraseVerifiedReceiverStage() {
        val source = workspace()
        val receipt = stage(source,"abc".toByteArray())
        val offer = offer(receipt)
        val root = temp.newFolder().toPath()
        val target = PrivateCopyStager(root)
        val output = object : OutputStream() {
            private var count = 0
            override fun write(b: Int) { if (++count > PeerTransferFrame.SIZE) throw IOException("Fixture lost ACK") }
        }
        denied {
            PeerTransferExchange.receive(approve(offer,target),peer,target,
                ByteArrayInputStream(frame(offer,PeerTransferFrame.Kind.OFFER)+"abc".toByteArray()+
                    frame(offer,PeerTransferFrame.Kind.BODY_END)),output)
        }
        val path = java.nio.file.Files.list(root).use { paths ->
            paths.filter { it.fileName.toString().endsWith(".stage") }.findFirst().orElseThrow()
        }
        val id = UUID.fromString(path.fileName.toString().removeSuffix(".stage"))
        assertEquals(CopyPhase.VERIFIED,target.checkpoint(id)?.progress?.phase)
        assertEquals(receipt.evidence,target.revalidate(id).evidence)
    }
}
