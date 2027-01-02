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

class RecoveryInventoryTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun source() = ByteArrayInputStream("abc".toByteArray())
    private fun expectIo(block: () -> Unit) {
        try { block() } catch (_: IOException) { return }
        throw AssertionError("Expected IOException")
    }
    private class Target(override val fingerprint: String = "a".repeat(64)) : NewDocumentTarget {
        private val data = ByteArrayOutputStream()
        override fun checkEmpty() { check(data.size() == 0) }
        override fun openOutput() = data
        override fun openRead() = ByteArrayInputStream(data.toByteArray())
        override fun checkAfter(expectedBytes: Long) { check(data.size().toLong() == expectedBytes) }
    }
    @Test fun explicitVirtualRepresentationIsBoundToSourceAndNeverUsesOriginalLength() {
        val pdf = "application/pdf"
        val text = "text/plain"
        val offers = arrayOf(text,pdf,text,"application/x-unknown")
        assertEquals(listOf(pdf,text),VirtualRepresentation.offered(offers))
        assertEquals(emptyList<String>(),VirtualRepresentation.offered(null))
        assertEquals("virtual-export.pdf",VirtualRepresentation.name(pdf))
        expectIo { VirtualRepresentation.requireOffered(pdf,arrayOf(text)) }
        expectIo { VirtualRepresentation.offered(arrayOf("image/*")) }
        expectIo { VirtualRepresentation.offered(Array(65) { text }) }
        expectIo { VirtualRepresentation.name("application/x-unknown") }
        val stager = PrivateCopyStager(temporary.newFolder().toPath())
        val sourceHash = "b".repeat(64)
        val exclusion = MergeSourceExclusion.forVirtualSource(sourceHash)
        val id = UUID.randomUUID()
        val receipt = stager.stageVirtualRepresentation(id,exclusion,{ false },{}) { consume ->
            VirtualRepresentation.requireOffered(pdf,offers)
            consume(::source,{ false },null)
        }
        assertEquals(3L,receipt.evidence.bytes)
        assertEquals(exclusion.commitment,stager.checkpoint(id)?.mergeSourcesSha256)
        expectIo { stager.exportNewDocument(receipt,Target()) }
        val original = Target(sourceHash)
        expectIo { stager.exportMergedDocument(receipt,original,exclusion) }
        assertEquals(0,original.openRead().readBytes().size)
        val fresh = Target()
        stager.exportMergedDocument(receipt,fresh,exclusion)
        assertArrayEquals("abc".toByteArray(),fresh.openRead().readBytes())
        val changed = UUID.randomUUID()
        expectIo { stager.stageVirtualRepresentation(changed,exclusion,{ false },{}) { consume ->
            consume(::source,{ false },null)
            VirtualRepresentation.requireOffered(pdf,arrayOf(text))
        } }
        assertEquals(CopyPhase.FAILED,stager.checkpoint(changed)?.progress?.phase)
        val oversized = UUID.randomUUID()
        expectIo { stager.stageVirtualRepresentation(oversized,exclusion,{ false },{}) { consume ->
            consume({ error("Oversized representation opened") },{ false },ExportPolicy.MAX_BYTES+1)
        } }
        assertEquals(CopyPhase.FAILED,stager.checkpoint(oversized)?.progress?.phase)
    }

    @Test fun inventoryDoesNotModifyAndCountsUnknownEntries() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val id = UUID.randomUUID()
        stager.stage(id, ::source, 3)
        val before = stager.checkpoint(id)
        Files.write(root.resolve("unknown"), byteArrayOf(1))
        Files.createSymbolicLink(root.resolve("link"), root.resolve("unknown"))
        val inventory = stager.recoveryInventory()
        assertEquals(3, inventory.regularEntries)
        assertEquals(3, inventory.protectedEntries)
        assertEquals(RecoveryCandidate(before!!), inventory.candidates.single())
        assertEquals(before, stager.checkpoint(id))
        assertTrue(Files.isSymbolicLink(root.resolve("link")))
    }
    @Test fun committedExternalCanExplicitlyDiscardWithoutTouchingTarget() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val id = UUID.randomUUID()
        val target = Target()
        stager.exportNewDocument(stager.stage(id, ::source, 3), target)
        val candidate = stager.recoveryInventory().candidates.single()
        assertEquals(StageDiscardResult.REMOVED, stager.discardRecovery(candidate))
        assertEquals(StageDiscardResult.ALREADY_ABSENT, stager.discardRecovery(candidate))
        assertArrayEquals("abc".toByteArray(), target.openRead().readBytes())
        assertEquals(candidate.checkpoint, stager.checkpoint(id))
        assertTrue(stager.recoveryInventory().candidates.isEmpty())

        val first = stager.stage(UUID.randomUUID(),::source,3)
        val second = stager.stage(UUID.randomUUID(),::source,3)
        val third = stager.stage(UUID.randomUUID(),::source,3)
        val unpublished = stager.stage(UUID.randomUUID(),::source,3)
        val external = listOf(Target("b".repeat(64)),Target("c".repeat(64)),Target("d".repeat(64)))
        listOf(first,second,third).zip(external).forEach { (receipt,out) ->
            stager.exportNewDocument(receipt,out)
        }
        val inventory = stager.recoveryInventory()
        val offered = RecoveryCleanup.offered(inventory)
        assertEquals(3,offered.size)
        val selected = listOf(first,second,third).map { r ->
            offered.single { it.checkpoint.id == r.operationId }
        }
        assertNull(RecoveryCleanup.create(inventory,listOf(selected[0].copy())))
        assertNull(RecoveryCleanup.create(inventory,listOf(selected[0],selected[0])))
        assertNull(RecoveryCleanup.create(inventory,listOf(inventory.candidates.single {
            it.checkpoint.id == unpublished.operationId
        })))
        val cancelled = requireNotNull(RecoveryCleanup.create(inventory,selected))
            .execute(stager) { true }
        assertEquals(listOf(RecoveryCleanup.State.CANCELLED,RecoveryCleanup.State.NOT_ATTEMPTED,
            RecoveryCleanup.State.NOT_ATTEMPTED),cancelled.map { it.state })
        val plan = requireNotNull(RecoveryCleanup.create(inventory,selected))
        Files.write(root.resolve("${second.operationId}.stage"),"bad".toByteArray())
        val results = plan.execute(stager) { false }
        assertEquals(listOf(RecoveryCleanup.State.REMOVED,RecoveryCleanup.State.UNCONFIRMED,
            RecoveryCleanup.State.NOT_ATTEMPTED),results.map { it.state })
        assertFalse(Files.exists(root.resolve("${first.operationId}.stage")))
        assertArrayEquals("bad".toByteArray(),Files.readAllBytes(root.resolve("${second.operationId}.stage")))
        for (r in listOf(third,unpublished)) assertArrayEquals("abc".toByteArray(),
            Files.readAllBytes(root.resolve("${r.operationId}.stage")))
        for (out in external) assertArrayEquals("abc".toByteArray(),out.openRead().readBytes())
        expectIo { plan.execute(stager) { false } }
        val absent = requireNotNull(RecoveryCleanup.create(inventory,listOf(selected[0])))
            .execute(stager) { false }
        assertEquals(RecoveryCleanup.State.ALREADY_ABSENT,absent.single().state)
    }
    @Test fun verifiedDiscardLeavesCancellationTombstone() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(UUID.randomUUID(), ::source, 3)
        val candidate = stager.recoveryInventory().candidates.single()
        stager.discardRecovery(candidate)
        assertEquals(CopyPhase.CANCELLED, stager.checkpoint(receipt.operationId)?.progress?.phase)
        expectIo { stager.discardRecovery(candidate) }
        expectIo { stager.publishPrivate(receipt) }
    }
    @Test fun uncertainAndPrivatePublicationProtected() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val a = stager.stage(UUID.randomUUID(), ::source, 3)
        val b = stager.stage(UUID.randomUUID(), ::source, 3)
        stager.publishPrivate(b)
        CopyCheckpointStore(root).beginExternalPublication(a.operationId, 2, "b".repeat(64))
        stager.recoverInterrupted(a.operationId)
        assertTrue(stager.recoveryInventory().candidates.isEmpty())
        for (id in listOf(a.operationId,b.operationId)) {
            expectIo { stager.discardRecovery(RecoveryCandidate(stager.checkpoint(id)!!)) }
            assertTrue(Files.exists(root.resolve("$id.stage")))
        }
    }
    @Test fun interruptedExternalPublicationCanBeReviewedWithoutChangingItsProtectedState() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(UUID.randomUUID(),::source,3)
        val fingerprint = "b".repeat(64)
        val journal = CopyCheckpointStore(root)
        journal.beginExternalPublication(receipt.operationId,2,fingerprint)
        val pending = stager.recoveryInventory().externalReviews.single()
        assertEquals(CopyPhase.PUBLISHING,pending.checkpoint.progress.phase)
        assertTrue(stager.recoveryInventory().candidates.isEmpty())
        assertTrue(stager.reviewExternalRecovery(pending,fingerprint,::source,{ false }) {})
        stager.recoverInterrupted(receipt.operationId)
        expectIo { stager.reviewExternalRecovery(pending,fingerprint,{ error("Stale target opened") },{ false }) {} }
        val candidate = stager.recoveryInventory().externalReviews.single()
        assertEquals(CopyPhase.UNRESOLVED,candidate.checkpoint.progress.phase)
        val before = Files.readAllBytes(root.resolve("${receipt.operationId}.checkpoint"))
        assertTrue(stager.reviewExternalRecovery(candidate,fingerprint,::source,{ false }) {})
        assertFalse(stager.reviewExternalRecovery(candidate,fingerprint,
            { ByteArrayInputStream("abd".toByteArray()) },{ false }) {})
        assertFalse(stager.reviewExternalRecovery(candidate,fingerprint,
            { ByteArrayInputStream(byteArrayOf()) },{ false }) {})
        expectIo { stager.reviewExternalRecovery(candidate,"c".repeat(64),
            { error("Wrong target opened") },{ false }) {} }
        expectIo { stager.reviewExternalRecovery(candidate,fingerprint,
            { error("Cancelled target opened") },{ true }) {} }
        var granted = true
        var closed = false
        var reads = 0
        try {
            stager.reviewExternalRecovery(candidate,fingerprint,{
                object : ByteArrayInputStream("abc".toByteArray()) {
                    override fun read(b: ByteArray,off: Int,len: Int): Int {
                        reads++
                        val n = super.read(b,off,len)
                        if (n > 0) granted = false
                        return n
                    }
                    override fun close() { closed = true; granted = true; super.close() }
                }
            },{ false }) {
                if (!granted) throw SecurityException("Synthetic denial during read")
            }
            fail("Denied result despite restored grant")
        } catch (_: SecurityException) { }
        assertTrue(closed)
        assertTrue(granted)
        assertEquals(1,reads)
        var finished = false
        try {
            stager.reviewExternalRecovery(candidate,fingerprint,{
                object : ByteArrayInputStream("abc".toByteArray()) {
                    override fun close() { finished = true; super.close() }
                }
            },{ false }) {
                if (finished) throw SecurityException("Synthetic final denial")
            }
            fail("Denied result after close")
        } catch (_: SecurityException) { }
        expectIo {
            stager.reviewExternalRecovery(candidate,fingerprint,{
                object : ByteArrayInputStream("abc".toByteArray()) {
                    override fun close() { throw IOException("Synthetic close failure") }
                }
            },{ false }) {}
        }
        expectIo { stager.discardRecovery(candidate) }
        assertArrayEquals(before,Files.readAllBytes(root.resolve("${receipt.operationId}.checkpoint")))
        assertArrayEquals("abc".toByteArray(),Files.readAllBytes(root.resolve("${receipt.operationId}.stage")))
        Files.write(root.resolve("${receipt.operationId}.stage"),"bad".toByteArray())
        expectIo { stager.reviewExternalRecovery(candidate,fingerprint,
            { error("Corrupt stage must not open target") },{ false }) {} }
    }

    @Test fun independentRecoveryCopyNeverReplaysOrChangesOldExportAndBindsExclusion() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(UUID.randomUUID(),::source,3)
        val oldFingerprint = "b".repeat(64)
        CopyCheckpointStore(root).beginExternalPublication(receipt.operationId,2,oldFingerprint)
        stager.recoverInterrupted(receipt.operationId)
        val original = stager.recoveryInventory().externalReviews.single()
        val oldJournal = Files.readAllBytes(root.resolve("${receipt.operationId}.checkpoint"))
        expectIo { stager.cloneInterruptedExport(original,receipt.operationId) { false } }
        expectIo { stager.cloneInterruptedExport(original,UUID.randomUUID()) { true } }
        val newId = UUID.randomUUID()
        val (copy,exclusion) = stager.cloneInterruptedExport(original,newId) { false }
        assertEquals(newId,copy.operationId)
        assertEquals(receipt.evidence,copy.evidence)
        assertEquals(1,exclusion.count)
        assertEquals(exclusion.commitment,stager.checkpoint(newId)?.mergeSourcesSha256)
        val previousTarget = Target(oldFingerprint)
        expectIo { stager.exportMergedDocument(copy,previousTarget,exclusion) }
        expectIo { stager.exportNewDocument(copy,Target()) }
        assertEquals(0,previousTarget.openRead().readBytes().size)
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(newId)?.progress?.phase)
        val newTarget = Target()
        stager.exportMergedDocument(copy,newTarget,exclusion)
        assertArrayEquals("abc".toByteArray(),newTarget.openRead().readBytes())
        assertEquals(CopyPhase.COMMITTED,stager.checkpoint(newId)?.progress?.phase)
        assertArrayEquals(oldJournal,Files.readAllBytes(root.resolve("${receipt.operationId}.checkpoint")))
        assertArrayEquals("abc".toByteArray(),Files.readAllBytes(root.resolve("${receipt.operationId}.stage")))
        assertEquals(original,stager.recoveryInventory().externalReviews.single())
        Files.write(root.resolve("${receipt.operationId}.stage"),"bad".toByteArray())
        expectIo { stager.cloneInterruptedExport(original,UUID.randomUUID()) { false } }
        assertArrayEquals(oldJournal,Files.readAllBytes(root.resolve("${receipt.operationId}.checkpoint")))
        // A derived export's missing prior source-set identities cannot be dropped.
        val secondRoot = temporary.newFolder().toPath()
        val bound = PrivateCopyStager(secondRoot)
        val exclusions = MergeSourceExclusion(listOf("c".repeat(64),"d".repeat(64)))
        val generated = ByteArray(22)
        val staged = bound.stageGeneratedArchive(UUID.randomUUID(),{ ByteArrayInputStream(generated) },
            generated.size.toLong(),exclusions) { false }
        CopyCheckpointStore(secondRoot).beginExternalPublication(staged.operationId,2,oldFingerprint,exclusions.commitment)
        val protected = bound.recoveryInventory().externalReviews.single()
        expectIo { bound.cloneInterruptedExport(protected,UUID.randomUUID()) { false } }
        assertEquals(protected.checkpoint,bound.checkpoint(staged.operationId))
    }

    @Test fun changedBytesAndSymlinkCannotBeDiscarded() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val id = UUID.randomUUID()
        stager.stage(id, ::source, 3)
        val candidate = stager.recoveryInventory().candidates.single()
        val stage = root.resolve("$id.stage")
        Files.write(stage, "abd".toByteArray())
        expectIo { stager.discardRecovery(candidate) }
        Files.delete(stage)
        val other = Files.write(root.resolve("other"), "abc".toByteArray())
        Files.createSymbolicLink(stage, other)
        expectIo { stager.discardRecovery(candidate) }
        assertTrue(Files.isSymbolicLink(stage))
        assertArrayEquals("abc".toByteArray(), Files.readAllBytes(other))
    }
    @Test fun staleCandidateCannotDiscardAfterExport() {
        val stager = PrivateCopyStager(temporary.newFolder().toPath())
        val receipt = stager.stage(UUID.randomUUID(), ::source, 3)
        val candidate = stager.recoveryInventory().candidates.single()
        stager.exportNewDocument(receipt, Target())
        expectIo { stager.discardRecovery(candidate) }
    }
    @Test fun malformedCheckpointAndUnownedStageProtected() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val id = UUID.randomUUID()
        stager.stage(id, ::source, 3)
        Files.write(root.resolve("$id.checkpoint"), "invalid".toByteArray())
        Files.write(root.resolve("${UUID.randomUUID()}.stage"), byteArrayOf(1))
        val inventory = stager.recoveryInventory()
        assertTrue(inventory.candidates.isEmpty())
        assertEquals(3, inventory.protectedEntries)
        assertEquals(1,inventory.protectedJournalCount)
        assertEquals(ProtectedRecoveryJournal(id,null,RecoveryPayloadObservation.UNKNOWN_OR_INCONSISTENT),
            inventory.protectedJournals.single())
        assertArrayEquals("invalid".toByteArray(),Files.readAllBytes(root.resolve("$id.checkpoint")))

        // A journal-only operation must remain inspectable without offering
        // a removal/retry action or falsely asserting a verified payload.
        val missing = UUID.randomUUID()
        val store = CopyCheckpointStore(root)
        store.begin(missing)
        store.advance(missing,0,CopyEvent.START)
        val before = store.read(missing)
        val observed = stager.recoveryInventory()
        assertEquals(2,observed.protectedJournalCount)
        assertTrue(observed.candidates.isEmpty())
        assertTrue(observed.externalReviews.isEmpty())
        assertTrue(ProtectedRecoveryJournal(missing,CopyPhase.STAGING,RecoveryPayloadObservation.ABSENT)
            in observed.protectedJournals)
        assertEquals(before,store.read(missing))

        // More than one page of retained records: exact stable membership,
        // no overlap, no mutation, no payload reads or effect admission.
        repeat(65) { n -> store.begin(UUID(0,n.toLong())) }
        val snapshot = stager.recoveryInventory()
        assertEquals(67,snapshot.protectedJournalCount)
        assertEquals(64,snapshot.protectedJournals.size)
        val tail = stager.protectedJournalPage(snapshot,64)
        assertEquals(3,tail.size)
        assertEquals(67,(snapshot.protectedJournals+tail).map { it.operationId }.toSet().size)
        assertEquals(snapshot.protectedJournals,stager.protectedJournalPage(snapshot,0))
        expectIo { stager.protectedJournalPage(snapshot,64) { true } }
        expectIo { stager.protectedJournalPage(snapshot,128) }
        assertEquals(before,store.read(missing))
        assertEquals(67,stager.recoveryInventory().protectedJournalCount)
    }
    @Test fun canRecoverQuotaAfterLoweringLimit() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val id = UUID.randomUUID()
        stager.stage(id, { ByteArrayInputStream(ByteArray(300)) }, 300)
        val lower = PrivateCopyStager(root, workspaceBytes = 1024)
        expectIo { lower.stage(UUID.randomUUID(), { error("must not open") }, 300) }
        lower.discardRecovery(lower.recoveryInventory().candidates.single())
        assertEquals(300L, lower.stage(UUID.randomUUID(), { ByteArrayInputStream(ByteArray(300)) }, 300).evidence.bytes)
    }
    @Test fun interruptedDiscardCanBeReselectedFromCancellationRecord() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(UUID.randomUUID(), ::source, 3)
        CopyCheckpointStore(root).advance(receipt.operationId, 2, CopyEvent.CANCEL)
        val reopened = PrivateCopyStager(root)
        val candidate = reopened.recoveryInventory().candidates.single()
        assertEquals(CopyPhase.CANCELLED, candidate.checkpoint.progress.phase)
        assertEquals(StageDiscardResult.REMOVED, reopened.discardRecovery(candidate))
        assertTrue(reopened.recoveryInventory().candidates.isEmpty())
        assertEquals(candidate.checkpoint, reopened.checkpoint(receipt.operationId))
    }

    @Test fun candidateWithUnexpectedPrivatePublicationIsProtected() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(UUID.randomUUID(), ::source, 3)
        val candidate = stager.recoveryInventory().candidates.single()
        Files.write(root.resolve("${receipt.operationId}.published"), byteArrayOf(9))
        assertTrue(stager.recoveryInventory().candidates.isEmpty())
        expectIo { stager.discardRecovery(candidate) }
        assertTrue(Files.exists(root.resolve("${receipt.operationId}.stage")))
    }

    @Test fun cancelledInventoryOrDiscardHasNoEffect() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val id = UUID.randomUUID()
        stager.stage(id, ::source, 3)
        val candidate = stager.recoveryInventory().candidates.single()
        expectIo { stager.recoveryInventory { true } }
        expectIo { stager.discardRecovery(candidate) { true } }
        assertTrue(Files.exists(root.resolve("$id.stage")))
        assertEquals(candidate.checkpoint,stager.checkpoint(id))

        // Cancel immediately after the journal transition, not during the
        // earlier readback. The payload must survive and remain selectable.
        expectIo {
            stager.discardRecovery(candidate) {
                stager.checkpoint(id)?.progress?.phase == CopyPhase.CANCELLED
            }
        }
        val retained = stager.recoveryInventory().candidates.single()
        assertEquals(CopyPhase.CANCELLED,retained.checkpoint.progress.phase)
        assertArrayEquals("abc".toByteArray(),Files.readAllBytes(root.resolve("$id.stage")))
        assertEquals(StageDiscardResult.REMOVED,stager.discardRecovery(retained))
        assertTrue(stager.recoveryInventory().candidates.isEmpty())

        val second = stager.stage(UUID.randomUUID(),::source,3)
        val selected = stager.recoveryInventory().candidates.single()
        val path = root.resolve("${second.operationId}.stage")
        val original = root.resolve("original-recovery")
        val replacement = Files.write(root.resolve("replacement-recovery"),"abc".toByteArray())
        var swapped = false
        expectIo {
            stager.discardRecovery(selected) {
                if (!swapped && stager.checkpoint(second.operationId)?.progress?.phase == CopyPhase.CANCELLED) {
                    swapped = true
                    Files.move(path,original)
                    Files.move(replacement,path)
                }
                false
            }
        }
        assertTrue(swapped)
        assertTrue(Files.exists(path))
        assertTrue(Files.exists(original))
        assertFalse(Files.isSameFile(path,original))
        assertEquals(CopyPhase.CANCELLED,stager.checkpoint(second.operationId)?.progress?.phase)
    }
    @Test fun retainedTerminalCopyRestoresToFreshDocumentWithoutRearmingOldOperation() {
        val root = temporary.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val exported = stager.stage(UUID.randomUUID(),::source,3)
        val previous = Target("b".repeat(64))
        stager.exportNewDocument(exported,previous)
        val cancelled = stager.stage(UUID.randomUUID(),::source,3)
        val journal = CopyCheckpointStore(root)
        journal.advance(cancelled.operationId,2,CopyEvent.CANCEL)
        val unpublished = stager.stage(UUID.randomUUID(),::source,3)
        val inventory = stager.recoveryInventory()
        val old = inventory.candidates.single { it.checkpoint.id == exported.operationId }
        val stopped = inventory.candidates.single { it.checkpoint.id == cancelled.operationId }
        val verified = inventory.candidates.single { it.checkpoint.id == unpublished.operationId }
        expectIo { stager.cloneRetainedRecovery(verified,UUID.randomUUID()) { false } }
        expectIo { stager.cloneRetainedRecovery(old,old.checkpoint.id) { false } }
        val noEffect = UUID.randomUUID()
        expectIo { stager.cloneRetainedRecovery(stopped,noEffect) { true } }
        assertNull(stager.checkpoint(noEffect))
        for (candidate in listOf(old,stopped)) {
            val id = candidate.checkpoint.id
            val bytesBefore = Files.readAllBytes(root.resolve("$id.stage"))
            val recordBefore = Files.readAllBytes(root.resolve("$id.checkpoint"))
            val (copy,exclusion) = stager.cloneRetainedRecovery(candidate,UUID.randomUUID()) { false }
            assertEquals(candidate.checkpoint.evidence,copy.evidence)
            val fresh = Target("c".repeat(64))
            if (candidate === old) {
                assertNotNull(exclusion)
                val blocked = Target(previous.fingerprint)
                expectIo { stager.exportMergedDocument(copy,blocked,requireNotNull(exclusion)) }
                assertEquals(0,blocked.openRead().readBytes().size)
                expectIo { stager.exportNewDocument(copy,fresh) }
                stager.exportMergedDocument(copy,fresh,requireNotNull(exclusion))
            } else {
                assertNull(exclusion)
                stager.exportNewDocument(copy,fresh)
            }
            assertArrayEquals(bytesBefore,fresh.openRead().readBytes())
            assertArrayEquals(bytesBefore,Files.readAllBytes(root.resolve("$id.stage")))
            assertArrayEquals(recordBefore,Files.readAllBytes(root.resolve("$id.checkpoint")))
        }
        assertArrayEquals("abc".toByteArray(),previous.openRead().readBytes())
        Files.write(root.resolve("${cancelled.operationId}.stage"),"bad".toByteArray())
        expectIo { stager.cloneRetainedRecovery(stopped,UUID.randomUUID()) { false } }
        assertEquals(stopped.checkpoint,stager.checkpoint(cancelled.operationId))
        assertArrayEquals("bad".toByteArray(),Files.readAllBytes(root.resolve("${cancelled.operationId}.stage")))
        stager.discardRecovery(old)
        expectIo { stager.cloneRetainedRecovery(old,UUID.randomUUID()) { false } }
    }

}
