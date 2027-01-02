package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class VolumeCatalogTest {
    @Test fun observedStorageChangeInvalidatesPendingAndRunningSourceAdmission() {
        val session = StorageSessionGeneration()
        val old = session.capture()
        val picker = ExportPickerSession<Any,String>()
        assertTrue(picker.begin(old))
        assertTrue(session.current(old))
        session.invalidate()
        // Mirrors Activity invalidation: a result for the obsolete picker
        // is not admitted, even if the provider grant reappears.
        picker.clear()
        assertFalse(picker.receive("old target"))
        assertNull(picker.take())
        assertFalse(session.current(old))
        val fresh = session.capture()
        assertTrue(session.current(fresh))
        assertTrue(picker.begin(fresh))
        assertTrue(picker.receive("new target"))
        assertTrue(session.current(requireNotNull(picker.take()).first))
        session.invalidate()
        assertFalse(session.current(fresh))
        assertFalse(session.current(old))
    }

    @Test fun currentMountedRowsOnlyAndNoLabelOrGenerationReuse() {
        val generation = Any()
        val a = VolumeCatalog.Row("USB",VolumeCatalog.State.MOUNTED,false,true,"hint-A")
        val b = VolumeCatalog.Row("USB",VolumeCatalog.State.READ_ONLY,false,true,"hint-B")
        val absent = VolumeCatalog.Row<String>("USB",VolumeCatalog.State.UNAVAILABLE,false,true,null)
        val unknown = VolumeCatalog.Row<String>("USB",VolumeCatalog.State.UNKNOWN,false,true,null)
        val noHint = VolumeCatalog.Row<String>("Shared",VolumeCatalog.State.MOUNTED,true,false,null)
        val rows = mutableListOf(a,b,absent,unknown,noHint)
        val snapshot = VolumeCatalog.Snapshot(generation,rows,false)
        rows.clear()
        assertFalse(snapshot.complete)
        assertEquals(5,snapshot.rows.size)
        assertSame(a,snapshot.select(a,generation))
        assertSame(b,snapshot.select(b,generation))
        assertSame(noHint,snapshot.select(noHint,generation))
        assertNull(snapshot.select(a.copy(),generation))
        assertNull(snapshot.select(absent,generation))
        assertNull(snapshot.select(unknown,generation))
        assertNull(snapshot.select(a,Any()))
        val nextGeneration = Any()
        val replacement = a.copy()
        val next = VolumeCatalog.Snapshot(nextGeneration,listOf(replacement),true)
        assertNull(next.select(a,nextGeneration))
        assertNull(next.select(replacement,generation))
        assertSame(replacement,next.select(replacement,nextGeneration))
        try {
            VolumeCatalog.Snapshot(generation,List(33) { a },true)
            fail("Oversized catalog")
        } catch (_: IllegalArgumentException) { }
    }
}
