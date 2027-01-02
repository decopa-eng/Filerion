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

class NewDocumentExportTest {
    @get:Rule val temporary = TemporaryFolder()
    private val id = UUID.fromString("11111111-2222-3333-4444-555555555555")
    private val identity = "a".repeat(64)
    private fun source() = ByteArrayInputStream("abc".toByteArray())
    private fun expectIo(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        throw AssertionError("Expected IOException")
    }

    private class Target(override var fingerprint: String) : NewDocumentTarget {
        var bytes = byteArrayOf()
        var opens = 0
        var beforeOpen: () -> Unit = {}
        var after: () -> Unit = {}
        var corrupt = false
        override fun checkEmpty() { if (bytes.isNotEmpty()) throw IOException("Not empty") }
        override fun openOutput(): OutputStream {
            beforeOpen()
            checkEmpty()
            opens++
            return object : ByteArrayOutputStream() {
                override fun close() { bytes = if (corrupt) byteArrayOf(1, 2, 3) else toByteArray() }
            }
        }
        override fun openRead() = ByteArrayInputStream(bytes)
        override fun checkAfter(expectedBytes: Long) {
            if (bytes.size.toLong() != expectedBytes) throw IOException("Wrong size")
            after()
        }
    }

    @Test fun exportRequestCodesRejectOldResultsAcrossCancellationLaunchFailureAndRecreation() {
        val codes = ExportRequestCodes()
        val first = requireNotNull(codes.allocate())
        assertNull(codes.allocate())
        assertFalse(codes.consume(first+1))
        assertTrue(codes.consume(first))
        assertFalse(codes.consume(first))
        val second = requireNotNull(codes.allocate())
        assertNotEquals(first,second)
        assertFalse(codes.consume(first))
        codes.clear() // launch failure
        val third = requireNotNull(codes.allocate())
        assertFalse(codes.consume(second))
        val recreated = ExportRequestCodes(codes.nextUnused)
        assertFalse(recreated.consume(third)) // no pending authority restored
        val fourth = requireNotNull(recreated.allocate())
        assertFalse(recreated.consume(third))
        assertTrue(recreated.consume(fourth))
        val boundary = ExportRequestCodes(ExportRequestCodes.LAST)
        assertEquals(ExportRequestCodes.LAST,requireNotNull(boundary.allocate()))
        boundary.clear()
        assertNull(boundary.allocate())
        assertNull(ExportRequestCodes(boundary.nextUnused).allocate())
        assertNull(ExportRequestCodes(-1).allocate())
        assertFalse(ExportRequestCodes.isExportCode(101))
    }

    @Test fun mergedSourceCommitmentSurvivesRestartAndRejectsEveryAliasOrMissingBinding() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val bytes = byteArrayOf(1,2,3,4,5,6,7)
        val plan = SplitMerge.inspect(7,3,{ ByteArrayInputStream(bytes) })
        val hashes = listOf("a","b","c","d").map { it.repeat(64) }
        val sources = MergeSourceExclusion(hashes)
        val receipt = stager.stageMergedParts(id,plan,sources,{ index, consume ->
            consume({ ByteArrayInputStream(bytes.copyOfRange(index*3,minOf(index*3+3,bytes.size))) },{ false })
        })
        val reopened = PrivateCopyStager(root)
        assertEquals(sources.commitment,reopened.checkpoint(id)?.mergeSourcesSha256)
        assertEquals(receipt,reopened.revalidate(id))
        val target = Target("e".repeat(64))
        expectIo { reopened.exportNewDocument(receipt,target) }
        expectIo { reopened.publishPrivate(receipt) }
        assertNull(CopyCheckpointStore(root).beginExternalPublication(id,2,target.fingerprint))
        assertNull(CopyCheckpointStore(root).advance(id,2,CopyEvent.BEGIN_PUBLISH))
        for (hash in hashes) {
            val alias = Target(hash)
            expectIo { reopened.exportMergedDocument(receipt,alias,sources) }
            assertEquals(0,alias.opens)
        }
        expectIo { reopened.exportMergedDocument(receipt,target,MergeSourceExclusion(hashes.dropLast(1))) }
        assertEquals(0,target.opens)
        assertEquals(CopyPhase.VERIFIED,reopened.checkpoint(id)?.progress?.phase)
        val equivalent = MergeSourceExclusion(hashes.reversed())
        target.beforeOpen = {
            assertEquals(sources.commitment,reopened.checkpoint(id)?.mergeSourcesSha256)
            assertEquals(target.fingerprint,reopened.checkpoint(id)?.externalTargetSha256)
        }
        assertEquals(receipt.evidence,reopened.exportMergedDocument(receipt,target,equivalent).evidence)
        val terminal = PrivateCopyStager(root).checkpoint(id)
        assertEquals(CopyPhase.COMMITTED,terminal?.progress?.phase)
        assertEquals(sources.commitment,terminal?.mergeSourcesSha256)
        assertArrayEquals(bytes,target.bytes)
        assertTrue(Files.size(root.resolve("$id.checkpoint")) <= 256)
        expectIo { reopened.exportMergedDocument(receipt,Target("f".repeat(64)),sources) }

        // Exercise the largest merged v5 record without allocating a 32 MiB fixture.
        val boundary = UUID.randomUUID()
        val checkpoints = CopyCheckpointStore(root)
        val max = StagedCopyEvidence(SplitMerge.MAX_BYTES,"1".repeat(64))
        assertNotNull(checkpoints.begin(boundary))
        assertNotNull(checkpoints.advance(boundary,0,CopyEvent.START))
        assertNotNull(checkpoints.recordVerified(boundary,1,max,sources.commitment))
        assertNotNull(checkpoints.beginExternalPublication(boundary,2,target.fingerprint,sources.commitment))
        assertNotNull(checkpoints.advance(boundary,3,CopyEvent.FAIL))
        assertEquals(CopyPhase.UNRESOLVED,checkpoints.read(boundary)?.progress?.phase)
        val path = root.resolve("$boundary.checkpoint")
        val canonical = Files.readAllBytes(path).toString(Charsets.UTF_8)
        assertTrue(canonical.startsWith("5|"))
        assertEquals(236,canonical.toByteArray(Charsets.UTF_8).size)
        assertTrue(Files.size(path) <= CopyCheckpointStore.MAX_RECORD_BYTES.toLong())
        assertEquals(sources.commitment,checkpoints.read(boundary)?.mergeSourcesSha256)
        val compactTarget = canonical.split('|')[6]
        assertEquals(43,compactTarget.length)
        for (bad in listOf(canonical.substringBeforeLast('|')+"|bad",
                           canonical.replace("|33554432|","|33554433|"),
                           canonical.replace("|33554432|","|033554432|"),
                           canonical.replace("|"+compactTarget+"|","|-|"))) {
            assertNotEquals(canonical,bad)
            Files.write(path,bad.toByteArray(Charsets.UTF_8))
            expectIo { checkpoints.read(boundary) }
        }
    }

    @Test fun exactExportBindsTargetBeforeWritingAndPreservesStage() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        val target = Target(identity)
        target.beforeOpen = {
            assertEquals(CopyPhase.PUBLISHING, stager.checkpoint(id)?.progress?.phase)
            assertEquals(identity, stager.checkpoint(id)?.externalTargetSha256)
        }
        assertEquals(NewDocumentReceipt(id, receipt.evidence, identity), stager.exportNewDocument(receipt, target))
        assertArrayEquals("abc".toByteArray(), target.bytes)
        assertArrayEquals(target.bytes, Files.readAllBytes(root.resolve("$id.stage")))
        assertEquals(CopyCheckpoint(id, 4, CopyProgress(CopyPhase.COMMITTED), receipt.evidence, identity),
            PrivateCopyStager(root).checkpoint(id))
    }

    @Test fun exportCanCompleteAtOriginalStageAdmissionBoundary() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root, workspaceBytes = 515, workspaceEntries = 3)
        val receipt = stager.stage(id, ::source, 3)
        val target = Target(identity)
        assertEquals(receipt.evidence, stager.exportNewDocument(receipt, target).evidence)
        assertEquals(1, target.opens)
        assertEquals(CopyPhase.COMMITTED, stager.checkpoint(id)?.progress?.phase)
        assertArrayEquals("abc".toByteArray(), target.bytes)
    }

    @Test fun insufficientJournalHeadroomStopsBeforeExternalEffect() {
        val root = temporary.newFolder().toPath()
        val original = PrivateCopyStager(root)
        val receipt = original.stage(id, ::source, 3)
        val limited = PrivateCopyStager(root, workspaceBytes = 514)
        val target = Target(identity)
        expectIo { limited.exportNewDocument(receipt, target) }
        assertEquals(0, target.opens)
        assertEquals(CopyPhase.VERIFIED, limited.checkpoint(id)?.progress?.phase)
    }

    @Test fun nonemptyTargetNeverOpened() {
        val stager = PrivateCopyStager(temporary.newFolder().toPath())
        val receipt = stager.stage(id, ::source, 3)
        val target = Target(identity).apply { bytes = "foreign".toByteArray() }
        expectIo { stager.exportNewDocument(receipt, target) }
        assertEquals(0, target.opens)
        assertArrayEquals("foreign".toByteArray(), target.bytes)
        assertEquals(CopyPhase.VERIFIED, stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun corruptOutputIsUnresolvedAndCannotReplay() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        val target = Target(identity).apply { corrupt = true }
        expectIo { stager.exportNewDocument(receipt, target) }
        val reopened = PrivateCopyStager(root)
        assertEquals(CopyPhase.UNRESOLVED, reopened.checkpoint(id)?.progress?.phase)
        assertEquals(identity, reopened.checkpoint(id)?.externalTargetSha256)
        expectIo { reopened.exportNewDocument(receipt, Target(identity)) }
        expectIo { reopened.publishPrivate(receipt) }
        expectIo { reopened.discardVerified(receipt) }
    }

    @Test fun reportedOutputCompletionErrorPreservesSourceAndNeverConfirms() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        var outputClosed = false
        var readbackOpened = false
        val target = object : NewDocumentTarget {
            override val fingerprint = identity
            override fun checkEmpty() {}
            override fun openOutput(): OutputStream = object : ByteArrayOutputStream() {
                override fun close() {
                    outputClosed = true
                    assertArrayEquals("abc".toByteArray(), toByteArray())
                    throw IOException("Synthetic reported peer failure")
                }
            }
            override fun openRead(): ByteArrayInputStream {
                readbackOpened = true
                throw AssertionError("Must not reopen after reported output failure")
            }
            override fun checkAfter(expectedBytes: Long) = error("Must not confirm")
        }
        expectIo { stager.exportNewDocument(receipt,target) }
        assertTrue(outputClosed)
        assertFalse(readbackOpened)
        assertEquals(CopyPhase.UNRESOLVED,stager.checkpoint(id)?.progress?.phase)
        assertEquals(identity,stager.checkpoint(id)?.externalTargetSha256)
        assertArrayEquals("abc".toByteArray(),Files.readAllBytes(root.resolve("$id.stage")))
        expectIo { stager.exportNewDocument(receipt,target) }
    }

    @Test fun reportedReadbackCompletionErrorNeverConfirmsAndCloses() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        val peerFailure = IOException("Synthetic reported input failure")
        val cleanupFailure = IOException("Synthetic close failure")
        var checks = 0
        var closes = 0
        var after = false
        var output = byteArrayOf()
        val target = object : NewDocumentTarget {
            override val fingerprint = identity
            override fun checkEmpty() {}
            override fun openOutput(): OutputStream = object : ByteArrayOutputStream() {
                override fun close() { output = toByteArray() }
            }
            override fun openRead() = object : ByteArrayInputStream(output) {
                override fun close() {
                    closeWithReportedErrorCheck(
                        { checks++; throw peerFailure },
                        { closes++; super.close(); throw cleanupFailure }
                    )
                }
            }
            override fun checkAfter(expectedBytes: Long) { after = true }
        }
        try {
            stager.exportNewDocument(receipt,target)
            fail("Expected reported readback failure")
        } catch (failure: IOException) {
            assertSame(peerFailure,failure)
            assertArrayEquals(arrayOf(cleanupFailure),failure.suppressed)
        }
        assertEquals(1,checks)
        assertEquals(1,closes)
        assertFalse(after)
        assertEquals(CopyPhase.UNRESOLVED,stager.checkpoint(id)?.progress?.phase)
        assertEquals(identity,stager.checkpoint(id)?.externalTargetSha256)
        assertArrayEquals("abc".toByteArray(),output)
        assertArrayEquals(output,Files.readAllBytes(root.resolve("$id.stage")))
        expectIo { stager.exportNewDocument(receipt,target) }

        val events = mutableListOf<String>()
        closeWithReportedErrorCheck({ events.add("check") },{ events.add("close") })
        assertEquals(listOf("check","close"),events)
        try {
            closeWithReportedErrorCheck({}, { throw cleanupFailure })
            fail("Expected close failure")
        } catch (failure: IOException) { assertSame(cleanupFailure,failure) }
    }

    @Test fun postCheckFailureNeverConfirms() {
        val stager = PrivateCopyStager(temporary.newFolder().toPath())
        val receipt = stager.stage(id, ::source, 3)
        val target = Target(identity).apply { after = { throw IOException("Revoked") } }
        expectIo { stager.exportNewDocument(receipt, target) }
        assertEquals(CopyPhase.UNRESOLVED, stager.checkpoint(id)?.progress?.phase)
        assertArrayEquals("abc".toByteArray(), target.bytes)
    }

    @Test fun changedFingerprintAfterWriteNeverConfirms() {
        val stager = PrivateCopyStager(temporary.newFolder().toPath())
        val receipt = stager.stage(id, ::source, 3)
        val target = Target(identity)
        target.after = { target.fingerprint = "b".repeat(64) }
        expectIo { stager.exportNewDocument(receipt, target) }
        assertEquals(CopyPhase.UNRESOLVED, stager.checkpoint(id)?.progress?.phase)
        assertEquals(identity, stager.checkpoint(id)?.externalTargetSha256)

        // A changed target observed after the journal intent, but before
        // opening output, must not receive any bytes.
        val second = stager.stage(UUID.randomUUID(),::source,3)
        val changed = Target(identity)
        var publishingChecks = 0
        expectIo {
            stager.exportNewDocument(second,changed) {
                if (stager.checkpoint(second.operationId)?.progress?.phase == CopyPhase.PUBLISHING &&
                    ++publishingChecks == 2) changed.fingerprint = "b".repeat(64)
                false
            }
        }
        assertEquals(0,changed.opens)
        assertEquals(CopyPhase.UNRESOLVED,stager.checkpoint(second.operationId)?.progress?.phase)
        assertEquals(identity,stager.checkpoint(second.operationId)?.externalTargetSha256)
        assertArrayEquals(byteArrayOf(),changed.bytes)

        // An identity change while the stream is open must be noticed before
        // close can restore it and before readback can confirm the wrong object.
        val third = stager.stage(UUID.randomUUID(),::source,3)
        var liveFingerprint = identity
        var closed = false
        var readback = false
        val transient = object : NewDocumentTarget {
            override val fingerprint: String get() = liveFingerprint
            override fun checkEmpty() {}
            override fun openOutput(): OutputStream = object : ByteArrayOutputStream() {
                override fun write(b: ByteArray,off: Int,len: Int) {
                    super.write(b,off,len)
                    liveFingerprint = "c".repeat(64)
                }
                override fun close() { closed = true; liveFingerprint = identity }
            }
            override fun openRead(): ByteArrayInputStream {
                readback = true
                return source()
            }
            override fun checkAfter(expectedBytes: Long) = error("Changed target confirmed")
        }
        expectIo { stager.exportNewDocument(third,transient) }
        assertTrue(closed)
        assertFalse(readback)
        assertEquals(identity,liveFingerprint)
        assertEquals(CopyPhase.UNRESOLVED,stager.checkpoint(third.operationId)?.progress?.phase)
        assertEquals(identity,stager.checkpoint(third.operationId)?.externalTargetSha256)
    }

    @Test fun observedTargetRevocationStopsPublicationAndPreservesProtectedStage() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id,::source,3)
        var granted = true
        val access = PublicationAccess { granted }
        var readback = false
        var bytes = byteArrayOf()
        val target = object : NewDocumentTarget {
            override val fingerprint = identity
            override fun checkEmpty() { access.requireCurrent() }
            override fun openOutput(): OutputStream = object : ByteArrayOutputStream() {
                override fun write(b: ByteArray,off: Int,len: Int) {
                    super.write(b,off,len)
                    granted = false
                }
                override fun close() {
                    bytes = toByteArray()
                }
            }
            override fun openRead(): ByteArrayInputStream {
                readback = true
                throw AssertionError("Denied target readback")
            }
            override fun checkAfter(expectedBytes: Long) = error("Denied target confirmed")
        }
        try {
            stager.exportNewDocument(receipt,target) { access.requireCurrent(); false }
            fail("Denied publication accepted")
        } catch (_: SecurityException) {}
        assertFalse(readback)
        assertArrayEquals("abc".toByteArray(),bytes)
        assertArrayEquals(bytes,Files.readAllBytes(root.resolve("$id.stage")))
        assertEquals(CopyPhase.UNRESOLVED,stager.checkpoint(id)?.progress?.phase)
        granted = true
        try { access.requireCurrent(); fail("Restored grant reused") }
        catch (_: SecurityException) {}
        expectIo { stager.exportNewDocument(receipt,Target(identity)) }
    }

    @Test fun cancellationBeforeEffectLeavesStageVerified() {
        val stager = PrivateCopyStager(temporary.newFolder().toPath())
        val receipt = stager.stage(id, ::source, 3)
        val target = Target(identity)
        expectIo { stager.exportNewDocument(receipt, target) { true } }
        assertEquals(0, target.opens)
        assertEquals(CopyPhase.VERIFIED, stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun cancelledAfterWriteIsUnresolved() {
        val stager = PrivateCopyStager(temporary.newFolder().toPath())
        val receipt = stager.stage(id, ::source, 3)
        val target = Target(identity)
        var cancelled = false
        target.after = { cancelled = true }
        expectIo { stager.exportNewDocument(receipt, target) { cancelled } }
        assertEquals(CopyPhase.UNRESOLVED, stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun externalCommitCannotUsePrivatePublicationCleanup() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        stager.exportNewDocument(receipt, Target(identity))
        Files.createLink(root.resolve("$id.published"), root.resolve("$id.stage"))
        expectIo { stager.revalidatePublication(id) }
        expectIo { stager.releasePublishedStage(PrivatePublicationReceipt(id, receipt.evidence)) }
        assertTrue(Files.exists(root.resolve("$id.stage")))
    }

    @Test fun interruptedBoundExportKeepsFingerprintAndNoReplay() {
        val root = temporary.newFolder().toPath()
        val receipt = PrivateCopyStager(root).stage(id, ::source, 3)
        CopyCheckpointStore(root).beginExternalPublication(id, 2, identity)
        val reopened = PrivateCopyStager(root)
        assertEquals(CopyPhase.UNRESOLVED, reopened.recoverInterrupted(id)?.progress?.phase)
        assertEquals(identity, reopened.checkpoint(id)?.externalTargetSha256)
        expectIo { reopened.exportNewDocument(receipt, Target(identity)) }
    }

    @Test fun badFingerprintAndReceiptDoNotOpenTarget() {
        val stager = PrivateCopyStager(temporary.newFolder().toPath())
        val receipt = stager.stage(id, ::source, 3)
        val invalid = Target("bad")
        expectIo { stager.exportNewDocument(receipt, invalid) }
        val target = Target(identity)
        expectIo { stager.exportNewDocument(receipt.copy(evidence = receipt.evidence.copy(bytes = 2)), target) }
        assertEquals(0, invalid.opens + target.opens)
        assertEquals(CopyPhase.VERIFIED, stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun outputOpenFailurePreservesBoundUncertainty() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        // Same-byte source replacement during target preflight must not
        // become a new authorized stage, even if the digest would match.
        val second = stager.stage(UUID.randomUUID(),::source,3)
        val path = root.resolve("${second.operationId}.stage")
        val moved = root.resolve("original-stage")
        val replacement = Files.write(root.resolve("replacement-stage"),"abc".toByteArray())
        val replacedSourceTarget = object : NewDocumentTarget {
            override val fingerprint = identity
            override fun checkEmpty() {
                Files.move(path,moved)
                Files.move(replacement,path)
            }
            override fun openOutput(): OutputStream = error("Changed source published")
            override fun openRead(): ByteArrayInputStream = error("Changed source readback")
            override fun checkAfter(expectedBytes: Long) = error("Changed source confirmed")
        }
        expectIo { stager.exportNewDocument(second,replacedSourceTarget) }
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(second.operationId)?.progress?.phase)
        assertFalse(Files.isSameFile(moved,path))
        assertArrayEquals("abc".toByteArray(),Files.readAllBytes(moved))
        val target = Target(identity).apply { beforeOpen = { throw IOException("Connection lost") } }
        expectIo { stager.exportNewDocument(receipt, target) }
        assertEquals(CopyPhase.UNRESOLVED, stager.checkpoint(id)?.progress?.phase)
        assertEquals(identity, stager.checkpoint(id)?.externalTargetSha256)
        assertArrayEquals("abc".toByteArray(), Files.readAllBytes(root.resolve("$id.stage")))
    }

    @Test fun malformedVersionThreeRecordsFailClosed() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(id, ::source, 3)
        val path = root.resolve("$id.checkpoint")
        val hash = receipt.evidence.sha256
        for (record in listOf(
            "3|$id|2|VERIFIED|3|$hash|$identity",
            "3|$id|3|PUBLISHING|3|$hash|bad",
            "3|$id|4|COMMITTED|3|$hash|${identity.uppercase()}",
            "3|$id|4|COMMITTED|03|$hash|$identity",
            "3|$id|3|COMMITTED|3|$hash|$identity"
        )) {
            Files.write(path, record.toByteArray())
            expectIo { CopyCheckpointStore(root).read(id) }
        }
    }

    @Test fun zeroByteExportIsVerifiedAndBound() {
        val stager = PrivateCopyStager(temporary.newFolder().toPath())
        val receipt = stager.stage(id, { ByteArrayInputStream(byteArrayOf()) }, 0)
        val target = Target(identity)
        assertEquals(0L, stager.exportNewDocument(receipt, target).evidence.bytes)
        assertEquals(1, target.opens)
        assertEquals(CopyPhase.COMMITTED, stager.checkpoint(id)?.progress?.phase)
    }
}
