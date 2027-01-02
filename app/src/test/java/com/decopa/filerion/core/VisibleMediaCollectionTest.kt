package com.decopa.filerion.core

import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class VisibleMediaCollectionTest {
    @Test fun boundedPagesRejectStaleOrUnorderedIdentityAndNeverInferGlobalAbsence() {
        val p = VisibleMediaCollection
        val kind = VisibleMediaCollection.Kind.IMAGES
        val stamp = VisibleMediaCollection.Stamp("v",4)
        fun row(id: Long) = VisibleMediaCollection.Row(id,"same",null,null)
        var observed = 0
        val first = p.collect(kind,0,null,stamp,generateSequence(1L) { it+1 }.map {
            observed++; row(it)
        },{ false }) { stamp }
        assertEquals(33,observed)
        assertEquals(32,first.rows.size)
        assertEquals(32L,first.nextAfter)
        val second = p.collect(kind,32,stamp,stamp,sequenceOf(row(33)),{ false }) { stamp }
        assertEquals(listOf(33L),second.rows.map { it.id })
        assertFalse(second.moreObserved)
        assertNull(second.nextAfter)
        val empty = p.collect(kind,0,null,stamp,emptySequence(),{ false }) { stamp }
        assertTrue(empty.rows.isEmpty())
        val noGeneration = p.collect(kind,0,null,null,
            (1L..33L).asSequence().map(::row),{ false }) { null }
        assertTrue(noGeneration.moreObserved)
        assertNull(noGeneration.nextAfter)
        fun reject(action: () -> Unit) {
            try { action(); fail("Invalid page admitted") } catch (_: IOException) {}
        }
        reject { p.collect(kind,32,stamp,stamp.copy(generation=5),
            sequence { error("Stale page opened") },{ false }) { stamp } }
        reject { p.collect(kind,32,stamp,stamp,sequenceOf(row(32)),{ false }) { stamp } }
        reject { p.collect(kind,0,null,stamp,sequenceOf(row(2),row(2)),{ false }) { stamp } }
        reject { p.collect(kind,0,null,stamp,sequenceOf(row(1)),{ false }) { stamp.copy(version="new") } }
    }
}
