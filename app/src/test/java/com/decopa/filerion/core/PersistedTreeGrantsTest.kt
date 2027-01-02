package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class PersistedTreeGrantsTest {
    @Test fun explicitReadConsentAndFreshExactGrantObservationRequired() {
        val policy = PersistedTreeGrants
        assertTrue(policy.mayPersist(true,true,true,true))
        assertFalse(policy.mayPersist(false,true,true,true))
        assertFalse(policy.mayPersist(true,false,true,true))
        assertFalse(policy.mayPersist(true,true,false,true))
        assertFalse(policy.mayPersist(true,true,true,false))
        val row = PersistedTreeGrants.Row("tree-A",true,false,1)
        val writeOnly = PersistedTreeGrants.Row("tree-B",false,true,2)
        val snapshot = policy.observe(listOf(row,writeOnly))
        assertTrue(policy.mayOpen(row,snapshot,true))
        assertFalse(policy.mayOpen(row,snapshot,false))
        assertFalse(policy.mayOpen(writeOnly,snapshot,true))
        assertFalse(policy.mayOpen(row,policy.observe(listOf(row.copy(persistedTime=3))),true))
        assertFalse(policy.mayOpen(row,policy.observe(listOf(row.copy(write=true))),true))
        assertFalse(policy.mayOpen(row,policy.observe(emptyList()),true))
        val partial = policy.observe(List(33) { PersistedTreeGrants.Row("tree-$it",true,false,1) })
        assertFalse(partial.complete)
        assertEquals(32,partial.rows.size)
        try { policy.observe(listOf(row,row.copy(write=true))); fail("Ambiguous root") }
        catch (_: IllegalArgumentException) { }
    }
}
