package com.decopa.filerion.core

import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class ExplorerNavigationOrderTest {
    private fun e(id: String, name: String, folder: Boolean = false) =
        DirectoryEntry(id, name, if (folder) "vnd.android.document/directory" else "text/plain", null, null)
    private fun listing(vararg entries: DirectoryEntry) = DirectoryResult.Entries(entries.toList(), true)
    private fun sort(rows: List<DirectoryEntry>, order: EntryOrder = EntryOrder.NAME_ASC) =
        EntryView.select(rows, "", order, Locale.ENGLISH).map { it.documentId }

    @Test fun naturalNumbersAscendingAndDescending() {
        val rows = listOf(e("10","file10"),e("2","file2"),e("1","file1"))
        assertEquals(listOf("1","2","10"),sort(rows))
        assertEquals(listOf("10","2","1"),sort(rows,EntryOrder.NAME_DESC))
    }

    @Test fun hugeDigitRunsAndLeadingZeros() {
        val rows = listOf(e("huge","9".repeat(4096)),e("large","1"+"0".repeat(100)),
            e("padded","0002"),e("two","2"),e("zero","0"),e("zeros","00"))
        assertEquals(listOf("zero","zeros","two","padded","large","huge"),sort(rows))
    }

    @Test fun multipleNumericRunsAndPrefix() {
        val rows = listOf(e("a","v2.10"),e("b","v2.2"),e("c","v10.1"),e("d","v2"))
        assertEquals(listOf("d","b","a","c"),sort(rows))
    }

    @Test fun foldersFirstAndUnknownSizeTieUsesNaturalOrder() {
        val rows = listOf(e("f","file1"),e("b","folder10",true),e("a","folder2",true))
        assertEquals(listOf("a","b","f"),sort(rows,EntryOrder.SIZE_DESC))
        assertEquals(listOf("b","a","f"),sort(rows,EntryOrder.NAME_DESC))
    }

    @Test fun equalSanitizedLabelsTieByOpaqueIdentity() {
        val rows = listOf(e("b","a\nb"),e("a","a\tb"))
        assertEquals(listOf("a","b"),sort(rows))
        assertSame(rows[1],EntryView.select(rows,"",EntryOrder.NAME_ASC,Locale.ENGLISH).first())
    }

    @Test fun localizedTextCollationPreserved() {
        val order = NaturalNameOrder(Locale.forLanguageTag("tr"))
        val collator = java.text.Collator.getInstance(Locale.forLanguageTag("tr"))
        for (a in listOf("I","İ","i","ı","ş","s")) for (b in listOf("I","İ","i","ı","ş","s")) {
            assertEquals(collator.compare(a,b).compareTo(0),order.compare(order.key(a),order.key(b)).compareTo(0))
        }
    }

    @Test fun comparatorTransitivityMixedTokens() {
        val order = NaturalNameOrder(Locale.ENGLISH)
        val names = listOf("0","00","1","1a","a","A","a1","a01","a2","a10","a-1","a 1","2a","é2","e2")
        val keys = names.map(order::key)
        for (a in keys) for (b in keys) {
            assertEquals(order.compare(a,b).compareTo(0),-order.compare(b,a).compareTo(0))
            for (c in keys) if (order.compare(a,b)<=0 && order.compare(b,c)<=0)
                assertTrue(order.compare(a,c)<=0)
        }
    }

    @Test fun longAlternatingRunsStayOrderedAtFullListingBound() {
        val prefix = "a1".repeat(2046) + "b"
        val rows = List(512) { index -> e(index.toString(), prefix + (511-index).toString()) }
        assertEquals((511 downTo 0).map { it.toString() },sort(rows))
        assertEquals((0..511).map { it.toString() },sort(rows,EntryOrder.NAME_DESC))
    }

    @Test fun ancestorJumpsRetainOpaqueIdsAndParent() {
        val a = e("opaque/a","same",true)
        val b = e("opaque:b","same",true)
        val c = e("opaque/c","third",true)
        val path = requireNotNull(requireNotNull(requireNotNull(FolderTrail.root().enter(a,listing(a)))
            .enter(b,listing(b))).enter(c,listing(c)))
        assertEquals(listOf("same","same","third"),path.labels())
        assertEquals("opaque:b",path.ancestor(2)?.currentId)
        assertEquals("opaque/a",path.ancestor(2)?.parentId)
        assertNull(path.ancestor(0)?.currentId)
        assertSame(path,path.ancestor(3))
        assertEquals("opaque/c",path.currentId)
    }

    @Test fun outOfRangeAncestorRejected() {
        val root = FolderTrail.root()
        assertNull(root.ancestor(-1))
        assertNull(root.ancestor(1))
        assertSame(root,root.ancestor(0))
    }

    @Test fun allDepthsAtMaximumTrail() {
        var path = FolderTrail.root()
        repeat(64) { i ->
            val child = e("id$i","folder",true)
            path = requireNotNull(path.enter(child,listing(child)))
        }
        for (depth in 0..64) {
            val prefix = requireNotNull(path.ancestor(depth))
            assertEquals(depth,prefix.depth)
            assertEquals(if (depth==0) null else "id${depth-1}",prefix.currentId)
            assertEquals(if (depth<2) null else "id${depth-2}",prefix.parentId)
        }
        assertNull(path.ancestor(65))
    }
}
