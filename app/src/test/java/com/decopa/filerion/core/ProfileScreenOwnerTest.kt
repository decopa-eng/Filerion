package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class ProfileScreenOwnerTest {
    @Test fun rejectedOrRetiredScreenCannotClearNewOwner() {
        val owner = ProfileScreenOwner()
        val first = requireNotNull(owner.acquire())
        assertNull(owner.acquire())
        assertTrue(owner.owns(first))
        assertFalse(owner.owns(null))
        owner.release(first)
        val second = requireNotNull(owner.acquire())
        assertFalse(owner.owns(first))
        owner.release(first)
        assertTrue(owner.owns(second))
        assertNull(owner.acquire())
        owner.release(second)
        assertFalse(owner.owns(second))
        assertNotNull(owner.acquire())
    }
}
