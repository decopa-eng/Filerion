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
    @Test fun unknownMetadataIsNotFabricated() {
        val row = entry("a")
        assertEquals(null, row.sizeBytes)
        assertEquals(null, row.modifiedMillis)
        assertFalse(row.isDirectory)
    }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankIdentity() { entry(" ") }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnboundedLimit() { DirectoryListing.collect(emptySequence(), 513) }
}
