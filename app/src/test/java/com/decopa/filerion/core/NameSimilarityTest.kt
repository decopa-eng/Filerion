package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class NameSimilarityTest {
    private fun row(id: String, name: String, mime: String?="text/plain") =
        DirectoryEntry(id,name,mime,null,null)
    private fun list(vararg rows: DirectoryEntry, complete: Boolean=true) =
        DirectoryResult.Entries(rows.toList(),complete)

    @Test fun thresholdAndOrderAreDeterministicAndDoNotAssertContentEquality() {
        val a=row("a","annualreport.txt")
        val b=row("b","annualreport2.txt")
        val c=row("c","annualreport2026.txt")
        val different=row("d","annualreport.pdf")
        val source=list(a,b,c,different)
        val low=requireNotNull(NameSimilarity.review(source,60))
        val high=requireNotNull(NameSimilarity.review(source,80))
        assertTrue(low.matchingPairs>high.matchingPairs)
        assertTrue(high.matchingPairs>0)
        assertEquals(low,NameSimilarity.review(list(different,c,b,a),60))
        assertTrue(low.hints.all { it.first !== different && it.second !== different })
        assertSame(a,low.hints.first().first)
        assertEquals(listOf(a,b,c,different),source.entries)
    }

    @Test fun unknownUnsupportedAndLongNamesExcludedAndPartialCoverageExplicit() {
        val a=row("a","report.txt")
        val b=row("b","REPORT.TXT")
        val report=requireNotNull(NameSimilarity.review(list(a,b,
            row("c","report.txt",null),row("d","report.txt","vnd.android.document/directory"),
            row("e","a".repeat(129)+".txt"),row("f","abc.txt"),row("g","report\u202e.txt"),
            complete=false),80))
        assertFalse(report.complete)
        assertEquals(2,report.considered)
        assertEquals(5,report.excluded)
        assertEquals(1,report.matchingPairs)
        assertEquals(100,report.hints.single().percent)
    }

    @Test fun boundedTopAndCandidateLimitNeverSilentlyTruncatePopulation() {
        val rows=(0 until NameSimilarity.MAX_FILES).map { row(it.toString().padStart(3,'0'),"same-name.txt") }
        val report=requireNotNull(NameSimilarity.review(DirectoryResult.Entries(rows,true),100))
        assertEquals(NameSimilarity.MAX_FILES*(NameSimilarity.MAX_FILES-1)/2,report.matchingPairs)
        assertEquals(NameSimilarity.MAX_PAIRS,report.hints.size)
        assertEquals("000",report.hints.first().first.documentId)
        assertEquals("001",report.hints.first().second.documentId)
        assertNull(NameSimilarity.review(DirectoryResult.Entries(rows+row("extra","same-name.txt"),true),80))
        assertNull(NameSimilarity.review(list(rows.first(),rows.first().copy()),80))
        assertNull(NameSimilarity.review(list(rows.first()),59))
    }
}
