package com.decopa.filerion.core

import java.io.IOException
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

/** Synthetic contract conformance only. The in-memory journal and conditional
 * adapter deliberately do not establish device/provider durability. */
class ConditionalMoveTest {
    private val a = DestinationIdentity("provider-a","root-a","folder-a")
    private val b = DestinationIdentity("provider-b","root-b","folder-b")
    private val evidence = StagedCopyEvidence(3,"a".repeat(64))
    private val source = ConditionalMove.ObjectVersion(a,"source","version-1","a.txt","text/plain",evidence)
    private val target = ConditionalMove.ObjectVersion(b,"target","version-2","a.txt","text/plain",evidence)
    private val contract = ConditionalMove.Contract("fixture-qualified-move",1,a,b)
    private fun intent() = ConditionalMove.Intent(UUID.randomUUID(),contract,source,target)

    private class Journal : ConditionalMove.Journal {
        var record: ConditionalMove.Record? = null
        var rejectPhase: ConditionalMove.Phase? = null
        var unreadable = false
        var afterPending: () -> Unit = {}
        override fun read(id: UUID): ConditionalMove.Record? {
            if (unreadable) throw IOException("Journal unreadable")
            return record?.takeIf { it.intent.id == id }
        }
        override fun begin(record: ConditionalMove.Record): Boolean {
            if (this.record != null) return false
            this.record = record
            return true
        }
        override fun transition(expected: ConditionalMove.Record,next: ConditionalMove.Record): Boolean {
            if (record != expected || next.phase == rejectPhase) return false
            record = next
            if (next.phase == ConditionalMove.Phase.REMOVAL_PENDING) afterPending()
            return true
        }
    }

    private inner class Provider : ConditionalMove.Adapter {
        override var contract: ConditionalMove.Contract? = this@ConditionalMoveTest.contract
        var actualSource: ConditionalMove.ObjectVersion? = source
        var actualTarget: ConditionalMove.ObjectVersion? = target
        var granted = true
        var separation = ConditionalMove.Separation.DISTINCT
        var retention = ConditionalMove.Retention.DURABLE_AND_PROTECTED
        var beforeEffect: () -> Unit = {}
        var afterEffect: () -> Unit = {}
        var loseAcknowledgement = false
        var absenceObservable = true
        var afterObserve: () -> Unit = {}
        var calls = 0
        override fun observe(intent: ConditionalMove.Intent): ConditionalMove.Observation {
            val presence = if (actualSource != null) ConditionalMove.SourcePresence.PRESENT
                else if (absenceObservable && granted) ConditionalMove.SourcePresence.CONFIRMED_ABSENT
                else ConditionalMove.SourcePresence.UNKNOWN
            val result = ConditionalMove.Observation(actualSource,actualTarget,granted,granted,
                separation,retention,presence)
            afterObserve()
            return result
        }
        override fun removeIfExactAndTargetRetained(intent: ConditionalMove.Intent): ConditionalMove.Effect {
            calls++
            beforeEffect()
            // Synthetic conditional primitive; no check-then-unlink fallback.
            if (contract != intent.contract || actualSource != intent.source || actualTarget != intent.target ||
                !granted || separation != ConditionalMove.Separation.DISTINCT ||
                retention != ConditionalMove.Retention.DURABLE_AND_PROTECTED)
                return ConditionalMove.Effect.NotApplied
            actualSource = null
            afterEffect()
            if (loseAcknowledgement) throw IOException("Lost acknowledgement")
            return ConditionalMove.Effect.Applied(intent)
        }
    }

    @Test fun unknownContractAliasVersionOrRetentionNeverRemovesSource() {
        val plan = intent()
        val cases = listOf<Provider.() -> Unit>(
            { contract = null }, { actualSource = source.copy(version="replacement") },
            { actualTarget = target.copy(version="changed") }, { granted = false },
            { separation = ConditionalMove.Separation.UNKNOWN },
            { separation = ConditionalMove.Separation.ALIASED },
            { retention = ConditionalMove.Retention.UNKNOWN })
        for (change in cases) {
            val provider = Provider().apply(change)
            val before = provider.actualSource
            val journal = Journal()
            assertEquals(ConditionalMove.Result.REFUSED,ConditionalMove.execute(plan,provider,journal))
            assertEquals(0,provider.calls)
            assertEquals(before,provider.actualSource)
            assertNull(journal.record)
        }
        val alias = plan.copy(contract=contract.copy(target=a),target=source.copy(version="different"))
        val provider = Provider()
        assertEquals(ConditionalMove.Result.REFUSED,ConditionalMove.execute(alias,provider,Journal()))
        assertEquals(0,provider.calls)
        assertEquals(source,provider.actualSource)
    }

    @Test fun conditionalRemovalRequiresPendingJournalAndExactRetainedTarget() {
        val plan = intent()
        val journal = Journal()
        val provider = Provider().apply {
            beforeEffect = {
                assertEquals(ConditionalMove.Record(plan,ConditionalMove.Phase.REMOVAL_PENDING),journal.record)
            }
        }
        assertEquals(ConditionalMove.Result.COMMITTED,ConditionalMove.execute(plan,provider,journal))
        assertNull(provider.actualSource)
        assertEquals(target,provider.actualTarget)
        assertEquals(ConditionalMove.Phase.COMMITTED,journal.record?.phase)
        assertEquals(ConditionalMove.Result.REVIEW_REQUIRED,ConditionalMove.execute(plan,provider,journal))
        assertEquals(1,provider.calls)
    }

    @Test fun replacementAtEffectBoundaryOrCancellationPreservesSource() {
        val plan = intent()
        for (change in listOf<Provider.() -> Unit>(
            { actualSource = source.copy(version="new-source") },
            { actualTarget = target.copy(version="new-target") },
            { retention = ConditionalMove.Retention.UNKNOWN },
            { granted = false })) {
            val provider = Provider()
            provider.beforeEffect = { provider.change() }
            val journal = Journal()
            assertEquals(ConditionalMove.Result.NOT_APPLIED,ConditionalMove.execute(plan,provider,journal))
            assertNotNull(provider.actualSource)
            assertEquals(ConditionalMove.Phase.NOT_APPLIED,journal.record?.phase)
            assertEquals(ConditionalMove.Result.REVIEW_REQUIRED,ConditionalMove.execute(plan,provider,journal))
            assertEquals(1,provider.calls)
        }
        var cancelled = false
        val journal = Journal().apply { afterPending = { cancelled = true } }
        val provider = Provider()
        assertEquals(ConditionalMove.Result.NOT_APPLIED,ConditionalMove.execute(plan,provider,journal) { cancelled })
        assertEquals(source,provider.actualSource)
        assertEquals(0,provider.calls)
    }

    @Test fun ambiguousAcknowledgementOrConfirmationFailureNeverReplays() {
        val plan = intent()
        for (mode in 0..3) {
            val provider = Provider()
            val journal = Journal()
            when (mode) {
                0 -> provider.loseAcknowledgement = true
                1 -> provider.afterEffect = { provider.actualTarget = target.copy(version="changed") }
                2 -> journal.rejectPhase = ConditionalMove.Phase.COMMITTED
                3 -> provider.afterEffect = { provider.absenceObservable = false }
            }
            assertEquals(ConditionalMove.Result.UNRESOLVED,ConditionalMove.execute(plan,provider,journal))
            assertEquals(if (mode == 2) ConditionalMove.Phase.REMOVAL_PENDING else ConditionalMove.Phase.UNRESOLVED,
                journal.record?.phase)
            assertEquals(ConditionalMove.Result.REVIEW_REQUIRED,ConditionalMove.execute(plan,provider,journal))
            assertEquals(1,provider.calls)
        }
    }

    @Test fun unreadableOrRejectedPendingJournalCannotAuthorizeEffect() {
        val plan = intent()
        val provider = Provider()
        assertEquals(ConditionalMove.Result.REVIEW_REQUIRED,
            ConditionalMove.execute(plan,provider,Journal().apply { unreadable = true }))
        val journal = Journal().apply { rejectPhase = ConditionalMove.Phase.REMOVAL_PENDING }
        assertEquals(ConditionalMove.Result.UNRESOLVED,ConditionalMove.execute(plan,provider,journal))
        assertEquals(ConditionalMove.Phase.INTENT,journal.record?.phase)
        assertEquals(ConditionalMove.Result.REVIEW_REQUIRED,ConditionalMove.execute(plan,provider,journal))
        assertEquals(0,provider.calls)
        assertEquals(source,provider.actualSource)
        assertEquals(target,provider.actualTarget)

        val lostPending = Journal()
        val changed = Provider()
        changed.afterObserve = {
            if (lostPending.record?.phase == ConditionalMove.Phase.REMOVAL_PENDING)
                lostPending.unreadable = true
        }
        assertEquals(ConditionalMove.Result.UNRESOLVED,ConditionalMove.execute(plan,changed,lostPending))
        assertEquals(ConditionalMove.Phase.REMOVAL_PENDING,lostPending.record?.phase)
        assertEquals(0,changed.calls)
        assertEquals(source,changed.actualSource)
        assertEquals(target,changed.actualTarget)
    }
    @Test fun persistentMoveJournalReopensAndNeverReplaysConfirmedOrPendingEffect() {
        val dir = java.nio.file.Files.createTempDirectory("move-journal")
        try {
            val plan = intent()
            val provider = Provider()
            val journal = ConditionalMoveJournal(dir,plan)
            assertEquals(ConditionalMove.Result.COMMITTED,ConditionalMove.execute(plan,provider,journal))
            val reopened = ConditionalMoveJournal(dir,plan)
            assertEquals(ConditionalMove.Phase.COMMITTED,reopened.read(plan.id)?.phase)
            assertEquals(ConditionalMove.Result.REVIEW_REQUIRED,ConditionalMove.execute(plan,provider,reopened))
            assertEquals(1,provider.calls)
            val pendingPlan = intent()
            val interrupted = ConditionalMoveJournal(dir,pendingPlan)
            val first = ConditionalMove.Record(pendingPlan,ConditionalMove.Phase.INTENT)
            val pending = first.copy(phase=ConditionalMove.Phase.REMOVAL_PENDING)
            assertTrue(interrupted.begin(first))
            assertFalse(interrupted.begin(first))
            assertFalse(interrupted.transition(first,first.copy(phase=ConditionalMove.Phase.COMMITTED)))
            assertTrue(interrupted.transition(first,pending))
            val restored = ConditionalMoveJournal(dir,pendingPlan)
            assertEquals(pending,restored.read(pendingPlan.id))
            val untouched = Provider()
            assertEquals(ConditionalMove.Result.REVIEW_REQUIRED,ConditionalMove.execute(pendingPlan,untouched,restored))
            assertEquals(0,untouched.calls)
            assertEquals(source,untouched.actualSource)
            assertFalse(restored.transition(first,pending))
            val review = ConditionalMoveJournal.inspect(dir)
            assertTrue(review.complete)
            assertEquals(mapOf(plan.id to ConditionalMove.Phase.COMMITTED,
                pendingPlan.id to ConditionalMove.Phase.REMOVAL_PENDING),
                review.rows.associate { it.id to it.phase })
            assertEquals(pending,restored.read(pendingPlan.id))
            assertEquals(1,provider.calls)
            try {
                ConditionalMoveJournal.inspect(dir) { true }
                fail("Cancelled inspection")
            } catch (_: StagedCopy.Cancelled) {}
        } finally { dir.toFile().deleteRecursively() }
    }

    @Test fun persistentMoveJournalRejectsDifferentIntentCorruptionAndMissingPriorRecord() {
        val dir = java.nio.file.Files.createTempDirectory("move-journal")
        try {
            val plan = intent()
            val journal = ConditionalMoveJournal(dir,plan)
            val first = ConditionalMove.Record(plan,ConditionalMove.Phase.INTENT)
            assertTrue(journal.begin(first))
            val altered = plan.copy(source=source.copy(version="different"))
            val other = ConditionalMoveJournal(dir,altered)
            val provider = Provider()
            assertEquals(ConditionalMove.Result.REVIEW_REQUIRED,ConditionalMove.execute(altered,provider,other))
            assertEquals(0,provider.calls)
            val p = dir.resolve("${plan.id}.move.0")
            val original = java.nio.file.Files.readAllBytes(p)
            assertFalse(original.toString(Charsets.UTF_8).contains(source.objectId))
            assertFalse(original.toString(Charsets.UTF_8).contains(source.version))
            val corrupt = original.copyOf().apply { this[lastIndex] = if (this[lastIndex] == 48.toByte()) 49.toByte() else 48.toByte() }
            java.nio.file.Files.write(p,corrupt)
            assertEquals(ConditionalMove.Result.REVIEW_REQUIRED,ConditionalMove.execute(plan,provider,journal))
            assertArrayEquals(corrupt,java.nio.file.Files.readAllBytes(p))
            assertNull(ConditionalMoveJournal.inspect(dir).rows.single().phase)
            assertArrayEquals(corrupt,java.nio.file.Files.readAllBytes(p))
            java.nio.file.Files.write(p,original)
            assertTrue(journal.transition(first,first.copy(phase=ConditionalMove.Phase.REMOVAL_PENDING)))
            java.nio.file.Files.delete(p) // fixture simulates lost prior record
            assertEquals(ConditionalMove.Result.REVIEW_REQUIRED,ConditionalMove.execute(plan,provider,journal))
            assertEquals(0,provider.calls)
            assertEquals(source,provider.actualSource)
            assertTrue(java.nio.file.Files.exists(dir.resolve("${plan.id}.move.1")))

            // An orphaned or partially written operation still occupies its
            // full logical reservation. Do not fill the remaining slots with
            // new operations while earlier pending records need them.
            repeat(ConditionalMoveJournal.MAX_ENTRIES/3-1) { n ->
                java.nio.file.Files.write(dir.resolve("${UUID(0,n.toLong())}.move.0"),byteArrayOf(1))
            }
            val blocked = intent()
            val full = ConditionalMoveJournal(dir,blocked)
            assertEquals(ConditionalMove.Result.UNRESOLVED,ConditionalMove.execute(blocked,provider,full))
            assertNull(full.read(blocked.id))
            assertEquals(0,provider.calls)
            val fullReview = ConditionalMoveJournal.inspect(dir)
            assertTrue(fullReview.complete)
            assertEquals(256,fullReview.rows.size)
            assertTrue(fullReview.rows.all { it.phase == null })
            val missing = dir.resolve("missing")
            assertTrue(ConditionalMoveJournal.inspect(missing).complete)
            assertFalse(java.nio.file.Files.exists(missing))
            java.nio.file.Files.write(dir.resolve("unrecognized"),byteArrayOf(1))
            assertFalse(ConditionalMoveJournal.inspect(dir).complete)
        } finally { dir.toFile().deleteRecursively() }
    }

}
