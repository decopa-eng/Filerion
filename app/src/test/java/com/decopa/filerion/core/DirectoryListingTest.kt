package com.decopa.filerion.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectoryListingTest {
    private fun entry(id: String, name: String = "same") =
        DirectoryEntry(id, name, null, null, null)

    @Test fun emptyIsComplete() {
        assertEquals(DirectoryResult.Entries(emptyList(), true), DirectoryListing.collect(emptySequence()))
    }
    @Test fun equalDisplayNamesKeepDistinctIdentities() {
        val result = DirectoryListing.collect(sequenceOf(entry("a"), entry("b"))) as DirectoryResult.Entries
        assertEquals(listOf("a", "b"), result.entries.map { it.documentId })
        assertTrue(result.complete)
    }
    @Test fun duplicateIdentityFailsClosed() {
        assertEquals(DirectoryResult.Failure(ListingFailure.INVALID_PROVIDER_DATA),
            DirectoryListing.collect(sequenceOf(entry("a"), entry("a"))))
    }
    @Test fun limitUsesOneExtraRowAndReportsPartial() {
        var reads = 0
        val rows = generateSequence(0) { it + 1 }.map { reads++; entry(it.toString()) }
        val result = DirectoryListing.collect(rows, 2) as DirectoryResult.Entries
        assertEquals(2, result.entries.size)
        assertEquals(3, reads)
        assertFalse(result.complete)
    }
    @Test fun exactlyAtLimitIsComplete() {
        assertEquals(DirectoryResult.Entries(listOf(entry("a")), true),
            DirectoryListing.collect(sequenceOf(entry("a")), 1))
    }
    @Test fun cancelledBeforeRead() {
        val rows = sequence<DirectoryEntry> { error("must not read") }
        assertEquals(DirectoryResult.Failure(ListingFailure.CANCELLED),
            DirectoryListing.collect(rows, cancelled = { true }))
    }
    @Test fun cancellationDuringEmptyLookaheadDoesNotReportComplete() {
        var cancelled = false
        val rows = sequence<DirectoryEntry> { cancelled = true }
        assertEquals(DirectoryResult.Failure(ListingFailure.CANCELLED),
            DirectoryListing.collect(rows, cancelled = { cancelled }))
    }
    @Test fun deliveryDenialIsStickyWithinRequestAndIndependentAcrossTabs() {
        val listing = DirectoryResult.Entries(listOf(entry("a")),true)
        val denied = DirectoryResult.Failure(ListingFailure.DENIED)
        val cancelled = DirectoryResult.Failure(ListingFailure.CANCELLED)
        assertTrue(admitListingDelivery(listing,true) === listing)
        assertEquals(denied,admitListingDelivery(listing,false))
        assertEquals(denied,admitListingDelivery(denied,true))
        assertEquals(denied,admitListingDelivery(listing,true,denied))
        assertEquals(denied,admitListingDelivery(listing,false,listing))
        assertTrue(admitListingDelivery(cancelled,true) === cancelled)
        // A separate peer or newly queried request must not inherit another
        // request's denial or recover an earlier denied snapshot.
        assertTrue(admitListingDelivery(listing,true,null) === listing)
    }
    @Test fun providerFieldsRejectCoercionBeforeReadingAndPreserveUnknown() {
        val p = ProviderColumn
        // A missing value is not zero or an empty identity.
        assertEquals(null,p.text(ProviderColumn.Kind.ABSENT) { error("Absent text read") })
        assertEquals(null,p.integer(ProviderColumn.Kind.ABSENT) { error("Absent integer read") })
        assertEquals("opaque:001",p.text(ProviderColumn.Kind.TEXT) { "opaque:001" })
        assertEquals(0L,p.integer(ProviderColumn.Kind.INTEGER) { 0L })
        assertEquals(Long.MAX_VALUE,p.integer(ProviderColumn.Kind.INTEGER) { Long.MAX_VALUE })
        // Numeric IDs and MIME fields must not become text through coercion.
        for (kind in listOf(ProviderColumn.Kind.INTEGER,ProviderColumn.Kind.OTHER)) {
            try {
                p.text(kind) { error("Malformed text coerced") }
                throw AssertionError("Invalid text accepted")
            } catch (_: IllegalArgumentException) {}
        }
        // Strings such as "0", blobs and floating values must not be
        // interpreted as a valid size or modification timestamp.
        for (kind in listOf(ProviderColumn.Kind.TEXT,ProviderColumn.Kind.OTHER)) {
            try {
                p.integer(kind) { error("Malformed number coerced") }
                throw AssertionError("Invalid integer accepted")
            } catch (_: IllegalArgumentException) {}
        }
        try {
            p.text(ProviderColumn.Kind.TEXT) { null }
            throw AssertionError("Inconsistent provider text accepted")
        } catch (_: IllegalArgumentException) {}
    }

    @Test fun providerQueryContractPreservesIncompleteAndFailureAcrossObservation() {
        val ready = ProviderQueryState.READY
        val partial = ProviderQueryState.PARTIAL
        val unavailable = ProviderQueryState.UNAVAILABLE
        val invalid = ProviderQueryState.INVALID
        assertEquals(ready,ProviderQueryState.observe(null,null,null))
        assertEquals(ready,ProviderQueryState.observe(false,null,null))
        assertEquals(partial,ProviderQueryState.observe(true,null,null))
        assertEquals(partial,ProviderQueryState.observe(false,"partial",null))
        assertEquals(unavailable,ProviderQueryState.observe(true,"partial","failed"))
        assertEquals(invalid,ProviderQueryState.observe("false",null,null))
        assertEquals(invalid,ProviderQueryState.observe(null,1,null))
        assertEquals(invalid,ProviderQueryState.observe(null,null,false))
        val empty = DirectoryResult.Entries(emptyList(),true)
        val full = DirectoryListing.collect(sequenceOf(entry("a")))
        assertEquals(empty,ready.listing(empty))
        assertEquals(DirectoryResult.Entries(emptyList(),false),partial.combine(ready).listing(empty))
        assertEquals(DirectoryResult.Entries(listOf(entry("a")),false),ready.combine(partial).listing(full))
        assertEquals(DirectoryResult.Failure(ListingFailure.UNAVAILABLE),partial.combine(unavailable).listing(full))
        assertEquals(DirectoryResult.Failure(ListingFailure.INVALID_PROVIDER_DATA),invalid.combine(ready).listing(full))
        val denied = DirectoryResult.Failure(ListingFailure.DENIED)
        assertEquals(denied,invalid.listing(denied))
        ready.requireReady()
        for (state in listOf(partial,unavailable,invalid)) {
            try {
                ready.combine(state).requireReady()
                throw AssertionError("Incomplete exact metadata admitted")
            } catch (_: java.io.IOException) {}
        }
    }

    @Test fun identicalRowsCannotSubstituteAnotherProviderRootOrFolderObservation() {
        val row = entry("same-id","same-name")
        val plain = DirectoryListing.collect(sequenceOf(row)) as DirectoryResult.Entries
        val identity = TreeListingIdentity("provider.a","root-a","folder-a","root-a")
        val observed = plain.copy(treeIdentity=identity)
        assertTrue(DirectoryListing.containsUniqueRow(row,observed))
        assertTrue(observed.belongsTo("provider.a","root-a","folder-a"))
        assertFalse(observed.belongsTo("provider.b","root-a","folder-a"))
        assertFalse(observed.belongsTo("provider.a","root-b","folder-a"))
        assertFalse(observed.belongsTo("provider.a","root-a","folder-b"))
        assertFalse(observed.belongsTo(null,"root-a","folder-a"))
        assertFalse(plain.belongsTo("provider.a","root-a","folder-a"))
        assertFalse(DirectoryListing.containsUniqueRow(row.copy(),observed))
        val partial = ProviderQueryState.PARTIAL.listing(observed) as DirectoryResult.Entries
        assertFalse(partial.complete)
        assertEquals(identity,partial.treeIdentity)
        assertTrue(partial.belongsTo("provider.a","root-a","folder-a"))
        assertFalse(observed.treeIdentity == identity.copy(parentId="another-parent"))
        try {
            (observed.entries as MutableList<DirectoryEntry>).clear()
            throw AssertionError("Collected observation was mutable")
        } catch (_: UnsupportedOperationException) {}
        assertEquals(listOf(row),observed.entries)
    }

    @Test fun unknownMetadataIsNotFabricated() {
        val row = entry("a")
        assertEquals(null, row.sizeBytes)
        assertEquals(null, row.modifiedMillis)
        assertFalse(row.isDirectory)
    }
    @Test fun revalidationRequiresExactIdentityNameTypeAndPreviouslyKnownMetadata() {
        val expected = DirectoryEntry("id","Report.txt","text/plain",12,34)
        assertTrue(expected.matchesKnownMetadata(expected.copy()))
        for (changed in listOf(expected.copy(documentId="other"),
            expected.copy(displayName="report.txt"), expected.copy(mimeType="image/png"),
            expected.copy(mimeType=null), expected.copy(sizeBytes=13),
            expected.copy(sizeBytes=null), expected.copy(modifiedMillis=35),
            expected.copy(modifiedMillis=null))) {
            assertFalse(expected.matchesKnownMetadata(changed))
        }
        val unknown = expected.copy(sizeBytes=null,modifiedMillis=null)
        assertTrue(unknown.matchesKnownMetadata(unknown.copy()))
        assertTrue(unknown.matchesKnownMetadata(expected))
        assertFalse(unknown.matchesKnownMetadata(expected.copy(displayName="other.txt")))
        assertFalse(expected.matchesKnownMetadata(unknown))
        assertFalse(expected.copy(sizeBytes=0,modifiedMillis=0).matchesKnownMetadata(unknown))
    }

    @Test fun virtualRepresentationCannotBecomeRawByteAuthorityOrStorageEvidence() {
        val unknown = DirectoryEntry("id","report.txt","text/plain",12,34)
        val raw = unknown.copy(virtualDocument=false)
        val virtual = unknown.copy(virtualDocument=true)
        val other = raw.copy(documentId="other")
        val listing = DirectoryResult.Entries(listOf(virtual,other),true)
        assertTrue(unknown.rawFileCandidate)
        assertTrue(raw.rawFileCandidate)
        assertFalse(virtual.rawFileCandidate)
        assertTrue(unknown.matchesKnownMetadata(raw))
        assertFalse(raw.matchesKnownMetadata(unknown))
        assertFalse(raw.matchesKnownMetadata(virtual))
        assertFalse(virtual.matchesKnownMetadata(raw))
        assertFalse(virtual.matchesKnownMetadata(unknown))
        assertFalse(ExportPolicy.eligible(virtual,listing))
        assertFalse(FileChecksum.eligible(virtual,listing))
        assertFalse(ExternalViewPolicy.eligible(virtual,listing))
        assertEquals(null,LocalSharePolicy.mime(listOf(virtual,other),listing))
        assertTrue(ExportPolicy.eligible(other,listing))
        val report = requireNotNull(StorageAnalysis.analyze(listing))
        assertEquals(1,report.unknownKind)
        assertEquals(1,report.files)
        assertEquals(java.math.BigInteger.valueOf(12),report.knownBytes)
        val duplicate = DuplicateScan.scan(listing) { _,_ -> error("Virtual row must not be hashed") }
        assertEquals(1,duplicate.excluded)
        assertEquals(0,duplicate.hashed)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankIdentity() { entry(" ") }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnboundedLimit() { DirectoryListing.collect(emptySequence(), 513) }
}
