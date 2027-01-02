package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class ProviderCapabilityRegistryTest {
    @Test fun exactFreshObservationSeparatesConditionalReadFromUnqualifiedMutation() {
        val advertised = ProviderFlagHint.ADVERTISED_UNQUALIFIED
        val hints = ProviderFlagHints(advertised,advertised,advertised,advertised,advertised,advertised,advertised)
        val raw = DirectoryEntry("a","a.txt","text/plain",3,5,false,hints)
        val virtual = raw.copy(documentId="b",virtualDocument=true)
        val unknown = raw.copy(documentId="c",virtualDocument=null,providerHints=null)
        val identity = TreeListingIdentity("provider","root","root","root")
        val listing = DirectoryResult.Entries(listOf(raw,virtual,unknown),false,identity)
        val p = ProviderCapabilityRegistry
        val observed = requireNotNull(p.observe(raw,listing))
        assertEquals(identity,observed.scope)
        assertEquals("a",observed.objectId)
        assertEquals(1,observed.contractVersion)
        assertNull(observed.providerVersion)
        val read = ProviderCapabilityRegistry.Operation.RAW_READ
        val typed = ProviderCapabilityRegistry.Operation.TYPED_EXPORT
        val conditional = ProviderCapabilityRegistry.State.CONDITIONAL
        val unsupported = ProviderCapabilityRegistry.State.UNSUPPORTED
        val unqualified = ProviderCapabilityRegistry.State.UNKNOWN
        assertEquals(conditional,observed.assess(read,listing,true).state)
        assertEquals(unsupported,observed.assess(typed,listing,true).state)
        for (operation in ProviderCapabilityRegistry.Operation.entries.filter { it != read && it != typed }) {
            val assessed = observed.assess(operation,listing,true)
            assertEquals(unqualified,assessed.state)
            assertEquals(advertised,assessed.hint)
            assertEquals(ProviderCapabilityRegistry.Evidence.PROVIDER_ADVERTISEMENT,assessed.evidence)
        }
        // A known loss must not be forgotten when a grant returns.
        assertEquals(unqualified,observed.assess(read,listing,false).state)
        assertEquals(unqualified,observed.assess(read,listing,true).state)
        val revokedWrite = observed.assess(ProviderCapabilityRegistry.Operation.WRITE,listing,true)
        assertEquals(ProviderCapabilityRegistry.Evidence.NONE,revokedWrite.evidence)
        assertNull(revokedWrite.hint)
        // A different snapshot permanently expires this observation too.
        val stale = requireNotNull(p.observe(raw,listing))
        assertEquals(unqualified,stale.assess(read,listing.copy(),true).state)
        assertEquals(unqualified,stale.assess(read,listing,true).state)
        val newListing = listing.copy()
        val fresh = requireNotNull(p.observe(raw,newListing))
        assertEquals(conditional,fresh.assess(read,newListing,true).state)
        val v = requireNotNull(p.observe(virtual,listing))
        assertEquals(unsupported,v.assess(read,listing,true).state)
        assertEquals(conditional,v.assess(typed,listing,true).state)
        assertEquals(unqualified,requireNotNull(p.observe(unknown,listing)).assess(typed,listing,true).state)
        assertNull(p.observe(raw.copy(),listing))
        assertNull(p.observe(raw,listing.copy(treeIdentity=null)))
    }
}
