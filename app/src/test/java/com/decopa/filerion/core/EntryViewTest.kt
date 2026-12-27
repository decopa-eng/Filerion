package com.decopa.filerion.core

import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class EntryViewTest {
    private fun e(id: String, name: String, folder: Boolean = false,
                  size: Long? = null, modified: Long? = null) =
        DirectoryEntry(id, name, if (folder) "vnd.android.document/directory" else "text/plain", size, modified)
    private fun view(rows: List<DirectoryEntry>, query: String = "", order: EntryOrder = EntryOrder.NAME_ASC,
                     locale: Locale = Locale.ENGLISH) = EntryView.select(rows, query, order, locale)
    @Test fun foldersFirstInBothNameOrders() {
        val rows = listOf(e("f", "A"), e("b", "B", true), e("a", "A", true))
        assertEquals(listOf("a","b","f"), view(rows).map { it.documentId })
        assertEquals(listOf("b","a","f"), view(rows, order=EntryOrder.NAME_DESC).map { it.documentId })
    }
    @Test fun searchIsCaseInsensitiveAndLiteral() {
        val rows = listOf(e("1", "Report [1].txt"), e("2", "report 2.txt"))
        assertEquals(listOf("1"), view(rows, "REPORT [1]").map { it.documentId })
    }
    @Test fun turkishDottedCase() {
        assertEquals(1, view(listOf(e("a","İstanbul")), "istanbul", locale=Locale.forLanguageTag("tr")).size)
    }
    @Test fun sizeSortDoesNotTreatUnknownAsZero() {
        val rows = listOf(e("u","Unknown"), e("z","Zero",size=0), e("m","Max",size=Long.MAX_VALUE))
        assertEquals(listOf("m","z","u"), view(rows, order=EntryOrder.SIZE_DESC).map { it.documentId })
    }
    @Test fun dateSortUnknownLast() {
        val rows = listOf(e("u","Unknown"), e("o","Old",modified=1), e("n","New",modified=2))
        assertEquals(listOf("n","o","u"), view(rows, order=EntryOrder.MODIFIED_DESC).map { it.documentId })
    }
    @Test fun identicalNamesPreserveDistinctOriginalEntries() {
        val a=e("a","same"); val b=e("b","same")
        val rows=listOf(b,a)
        val result=view(rows)
        assertSame(a,result[0]); assertSame(b,result[1])
        assertEquals(listOf(b,a),rows)
    }
    @Test fun noMatchReturnsEmpty() {
        assertTrue(view(listOf(e("a","abc")), "xyz").isEmpty())
    }
    @Test fun displayedControlReplacementIsSearchable() {
        val original=e("a","a\nb")
        assertSame(original,view(listOf(original),"a\ufffdb").single())
    }
    @Test(expected=IllegalArgumentException::class)
    fun oversizedListingRejected() { view(List(513) { e(it.toString(),"a") }) }
}
