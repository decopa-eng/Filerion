package com.decopa.filerion.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ByteBudgetTest {
    @Test fun reserveAndRelease() {
        assertEquals(ByteBudget(100, 40), ByteBudget(100).reserve(60)?.release(20))
    }

    @Test fun rejectsOverBudget() {
        assertNull(ByteBudget(100, 90).reserve(11))
    }

    @Test fun rejectsOverflow() {
        assertNull(ByteBudget(Long.MAX_VALUE, Long.MAX_VALUE - 1).reserve(Long.MAX_VALUE))
    }

    @Test fun rejectsOverRelease() {
        assertNull(ByteBudget(100, 10).release(11))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeReservation() {
        ByteBudget(100).reserve(-1)
    }

    @Test fun exactLimitAllowed() {
        assertEquals(ByteBudget(100, 100), ByteBudget(100, 90).reserve(10))
    }
}
