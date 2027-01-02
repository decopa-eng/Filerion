package com.decopa.filerion.core

import java.io.IOException
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

/** Synthetic adapter conditions; not a real provider or durable journal. */
class ConditionalPublicationTest {
    private val scope = DestinationIdentity("p","root","folder")
    private val other = DestinationIdentity("p","root","staging")
    private val bytes = StagedCopyEvidence(3,"a".repeat(64))
    private val oldBytes = StagedCopyEvidence(4,"b".repeat(64))
    private val source = ConditionalMove.ObjectVersion(scope,"source","v1","source.txt","text/plain",bytes)
    private val old = ConditionalMove.ObjectVersion(scope,"old","v2","target.txt","text/plain",oldBytes)
    private val recovery = ConditionalMove.ObjectVersion(other,"backup","v3","backup.txt","text/plain",oldBytes)
    private fun rename() = ConditionalPublication.Intent(UUID.randomUUID(),
        ConditionalPublication.Contract("fixture-rename",1,ConditionalPublication.Kind.RENAME,scope,scope),
        source,"renamed.txt")
    private fun replace() = ConditionalPublication.Intent(UUID.randomUUID(),
        ConditionalPublication.Contract("fixture-replace",1,ConditionalPublication.Kind.REPLACE,scope,scope),
        source,old.exactName,old,recovery)

    private class Journal : ConditionalPublication.Journal {
        var record: ConditionalPublication.Record? = null
        var rejectPending = false
        var afterPending: () -> Unit = {}
        override fun read(id: UUID) = record?.takeIf { it.intent.id == id }
        override fun begin(record: ConditionalPublication.Record): Boolean {
            if (this.record != null) return false
            this.record = record
            return true
        }
        override fun transition(expected: ConditionalPublication.Record,next: ConditionalPublication.Record): Boolean {
            if (record != expected || (rejectPending && next.phase == ConditionalPublication.Phase.PUBLICATION_PENDING))
                return false
            record = next
            if (next.phase == ConditionalPublication.Phase.PUBLICATION_PENDING) afterPending()
            return true
        }
    }
    private class Provider(private val plan: ConditionalPublication.Intent) : ConditionalPublication.Adapter {
        override var contract: ConditionalPublication.Contract? = plan.contract
        var original: ConditionalMove.ObjectVersion? = plan.source
        var target = plan.oldTarget
        var backup = plan.recovery
        var oldBinding = ConditionalPublication.Binding.EXACT
        var targetBinding = if (target == null) ConditionalPublication.Binding.ABSENT else ConditionalPublication.Binding.EXACT
        var grants = true
        var inputsProtected = true
        var durable = false
        var calls = 0
        var before: () -> Unit = {}
        var after: () -> Unit = {}
        var loseAck = false
        override fun observe(intent: ConditionalPublication.Intent) = ConditionalPublication.Observation(
            original,target,backup,oldBinding,targetBinding,grants,inputsProtected,durable)
        override fun publishIfExact(intent: ConditionalPublication.Intent): ConditionalPublication.Effect {
            calls++
            before()
            val binding = if (intent.oldTarget == null) ConditionalPublication.Binding.ABSENT
                else ConditionalPublication.Binding.EXACT
            if (contract != intent.contract || original != intent.source || target != intent.oldTarget ||
                backup != intent.recovery || !grants || !inputsProtected ||
                oldBinding != ConditionalPublication.Binding.EXACT || targetBinding != binding)
                return ConditionalPublication.Effect.NotApplied
            val result = if (intent.contract.kind == ConditionalPublication.Kind.RENAME) {
                original = null
                oldBinding = ConditionalPublication.Binding.ABSENT
                intent.source.copy(exactName=intent.name,version="v4")
            } else requireNotNull(intent.oldTarget).copy(version="v4",mime=intent.source.mime,evidence=intent.source.evidence)
            target = result
            targetBinding = ConditionalPublication.Binding.EXACT
            durable = true
            after()
            if (loseAck) throw IOException("Lost acknowledgement")
            return ConditionalPublication.Effect.Applied(intent,result)
        }
    }

    @Test fun nativeRenameRequiresFreshExclusiveNameAndExactIdentity() {
        val plan = rename()
        val journal = Journal()
        val provider = Provider(plan)
        provider.before = {
            assertEquals(ConditionalPublication.Phase.PUBLICATION_PENDING,journal.record?.phase)
        }
        assertEquals(ConditionalPublication.Result.COMMITTED,ConditionalPublication.execute(plan,provider,journal))
        assertNull(provider.original)
        assertEquals(source.objectId,provider.target?.objectId)
        assertEquals(plan.name,provider.target?.exactName)
        assertEquals(bytes,provider.target?.evidence)
        assertEquals(ConditionalPublication.Result.REVIEW_REQUIRED,ConditionalPublication.execute(plan,provider,journal))
        assertEquals(1,provider.calls)
        val blocked = Provider(plan).apply { targetBinding = ConditionalPublication.Binding.UNKNOWN }
        assertEquals(ConditionalPublication.Result.REFUSED,ConditionalPublication.execute(plan,blocked,Journal()))
        assertEquals(0,blocked.calls)
        assertEquals(source,blocked.original)
        assertEquals(ConditionalPublication.Result.REFUSED,
            ConditionalPublication.execute(plan.copy(name="SOURCE.TXT"),Provider(plan),Journal()))
    }

    @Test fun verifiedReplacementRetainsSourceAndExactOldTargetRecovery() {
        val plan = replace()
        val provider = Provider(plan)
        val journal = Journal()
        provider.before = {
            assertEquals(ConditionalPublication.Phase.PUBLICATION_PENDING,journal.record?.phase)
            assertEquals(old,provider.target)
            assertEquals(recovery,provider.backup)
        }
        assertEquals(ConditionalPublication.Result.COMMITTED,ConditionalPublication.execute(plan,provider,journal))
        assertEquals(source,provider.original)
        assertEquals(recovery,provider.backup)
        assertEquals(bytes,provider.target?.evidence)
        assertEquals(old.objectId,provider.target?.objectId)
        for (invalid in listOf(plan.copy(recovery=null),plan.copy(recovery=old),
            plan.copy(recovery=recovery.copy(evidence=bytes)))) {
            val rejected = Provider(plan)
            assertEquals(ConditionalPublication.Result.REFUSED,ConditionalPublication.execute(invalid,rejected,Journal()))
            assertEquals(0,rejected.calls)
            assertEquals(old,rejected.target)
        }
    }

    @Test fun changedTargetSourceGrantOrProtectionAtEffectCannotOverwrite() {
        val plan = replace()
        val changes = listOf<Provider.() -> Unit>(
            { target = old.copy(version="unrelated") }, { original = source.copy(version="new") },
            { grants = false }, { inputsProtected = false }, { backup = null })
        for (change in changes) {
            val provider = Provider(plan)
            var targetBefore = old
            provider.before = { provider.change(); targetBefore = requireNotNull(provider.target) }
            val journal = Journal()
            assertEquals(ConditionalPublication.Result.NOT_APPLIED,ConditionalPublication.execute(plan,provider,journal))
            assertEquals(targetBefore,provider.target)
            assertNotNull(provider.original)
            assertEquals(ConditionalPublication.Result.REVIEW_REQUIRED,ConditionalPublication.execute(plan,provider,journal))
            assertEquals(1,provider.calls)
        }
        val rename = rename()
        val provider = Provider(rename)
        provider.before = { provider.target = old; provider.targetBinding = ConditionalPublication.Binding.EXACT }
        assertEquals(ConditionalPublication.Result.NOT_APPLIED,ConditionalPublication.execute(rename,provider,Journal()))
        assertEquals(old,provider.target)
        assertEquals(source,provider.original)
    }

    @Test fun uncertainPublicationAndMissingPendingJournalNeverReplay() {
        val plan = replace()
        for (mode in 0..4) {
            val provider = Provider(plan)
            val journal = Journal()
            when (mode) {
                0 -> provider.loseAck = true
                1 -> provider.after = { provider.backup = null }
                2 -> provider.after = { provider.target = provider.target?.copy(evidence=oldBytes) }
                3 -> provider.after = { provider.durable = false }
                4 -> provider.after = { provider.target = provider.target?.copy(version=old.version) }
            }
            assertEquals(ConditionalPublication.Result.UNRESOLVED,ConditionalPublication.execute(plan,provider,journal))
            assertEquals(ConditionalPublication.Phase.UNRESOLVED,journal.record?.phase)
            assertEquals(ConditionalPublication.Result.REVIEW_REQUIRED,ConditionalPublication.execute(plan,provider,journal))
            assertEquals(1,provider.calls)
        }
        val provider = Provider(plan)
        assertEquals(ConditionalPublication.Result.UNRESOLVED,
            ConditionalPublication.execute(plan,provider,Journal().apply { rejectPending=true }))
        var cancel = false
        val journal = Journal().apply { afterPending = { cancel=true } }
        assertEquals(ConditionalPublication.Result.NOT_APPLIED,ConditionalPublication.execute(plan,provider,journal) { cancel })
        assertEquals(0,provider.calls)
        assertEquals(old,provider.target)
        assertEquals(source,provider.original)
    }
}
