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
    @Test fun oversizedQueryNeverSearchesTruncatedPrefixAndRecoveryIsExplicit() {
        val name = "a".repeat(EntryView.MAX_QUERY_CHARS)
        val row = e("id",name)
        val rows = listOf(row)
        val prepared = EntryView.Prepared(rows,Locale.ENGLISH)
        assertSame(row,view(rows,name).single())
        assertTrue(view(rows,name+"b").isEmpty())
        assertTrue(prepared.select(name+"b",EntryOrder.NAME_ASC).isEmpty())
        val invalid = name + requireNotNull(EntryView.overflowReplacement(name.length,Int.MAX_VALUE))
        assertEquals(EntryView.MAX_QUERY_CHARS+1,invalid.length)
        assertTrue(prepared.select(invalid,EntryOrder.NAME_ASC).isEmpty())
        assertSame(row,prepared.select(name,EntryOrder.NAME_ASC).single())
        assertNull(EntryView.overflowReplacement(0,EntryView.MAX_QUERY_CHARS))
        assertEquals(EntryView.MAX_QUERY_CHARS+1,
            requireNotNull(EntryView.overflowReplacement(0,Int.MAX_VALUE)).length)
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

    @Test fun typeFilterUsesDeclaredMimeAndCombinesWithSearchAndOrdering() {
        val folder=e("folder","photo",true)
        val image=DirectoryEntry("image","photo.jpg","image/jpeg",10,1)
        val video=DirectoryEntry("video","photo.mp4","video/mp4",20,2)
        val fake=DirectoryEntry("fake","photo.jpg","text/plain",30,3)
        val unknown=DirectoryEntry("unknown","photo.jpg",null,null,null)
        val invalid=DirectoryEntry("invalid","photo.jpg","invalid mime",null,null)
        val archive=DirectoryEntry("zip","backup.zip","application/zip",40,4)
        val rows=listOf(folder,image,video,fake,unknown,invalid,archive)
        fun select(type: EntryFilter, query: String="") =
            EntryView.select(rows,query,EntryOrder.SIZE_DESC,Locale.ENGLISH,type)
        assertEquals(listOf(folder),select(EntryFilter.FOLDERS))
        assertEquals(listOf(image),select(EntryFilter.IMAGE,"PHOTO"))
        assertEquals(listOf(video),select(EntryFilter.VIDEO))
        assertEquals(listOf(fake),select(EntryFilter.DOCUMENT))
        assertEquals(listOf(archive),select(EntryFilter.ARCHIVE))
        assertEquals(listOf(archive,fake,video,image),select(EntryFilter.FILES))
        assertEquals(setOf(unknown,invalid),select(EntryFilter.UNKNOWN).toSet())
        assertTrue(select(EntryFilter.IMAGE,"backup").isEmpty())
        assertSame(image,select(EntryFilter.IMAGE).single())
        assertEquals(rows.size,select(EntryFilter.ALL).size)
    }

    @Test fun preparedSnapshotPreservesOrderIdentityAndDoesNotExposeItsCache() {
        val folder=e("folder","İstanbul 10",true)
        val image=DirectoryEntry("a","İstanbul 2","image/jpeg",10,1)
        val image2=DirectoryEntry("b","İstanbul 10","image/jpeg",20,2)
        val same=DirectoryEntry("c","İstanbul 10","image/jpeg",20,2)
        val unknown=DirectoryEntry("d","İstanbul 01",null,null,null)
        val rows=mutableListOf(same,image2,unknown,folder,image)
        val original=rows.toList()
        val locale=Locale.forLanguageTag("tr")
        val prepared=EntryView.Prepared(rows,locale)
        rows.clear()
        val first=prepared.select("istanbul",EntryOrder.NAME_ASC,EntryFilter.IMAGE)
        assertEquals(listOf(image,image2,same),first)
        assertSame(image,first.first())
        (first as MutableList<DirectoryEntry>).clear()
        assertEquals(listOf(image,image2,same),
            prepared.select("istanbul",EntryOrder.NAME_ASC,EntryFilter.IMAGE))
        for (order in EntryOrder.entries) {
            for (query in listOf("","istanbul","10","absent")) {
                for (type in listOf(EntryFilter.ALL,EntryFilter.IMAGE,EntryFilter.UNKNOWN)) {
                    val expected=EntryView.select(original,query,order,locale,type)
                    val actual=prepared.select(query,order,type)
                    assertEquals(expected.size,actual.size)
                    expected.zip(actual).forEach { (a,b) -> assertSame(a,b) }
                }
            }
        }
        assertEquals(listOf(folder,image,image2,same,unknown).toSet(),
            prepared.select("",EntryOrder.NAME_ASC).toSet())
    }

    @Test fun ascendingMetadataSortKeepsUnknownLastAndFoldersFirst() {
        val folder=e("folder","Folder",true)
        val zero=e("zero","File 2",size=0,modified=1)
        val tie=e("tie","File 10",size=0,modified=1)
        val max=e("max","Max",size=Long.MAX_VALUE,modified=Long.MAX_VALUE)
        val unknown=e("unknown","A unknown")
        val rows=listOf(unknown,tie,max,zero,folder)
        val prepared=EntryView.Prepared(rows,Locale.ENGLISH)
        for (order in listOf(EntryOrder.SIZE_ASC,EntryOrder.MODIFIED_ASC)) {
            val expected=listOf(folder,zero,tie,max,unknown)
            assertEquals(expected,view(rows,order=order))
            assertEquals(expected,prepared.select("",order))
            assertEquals(listOf(zero,tie),prepared.select("file",order,EntryFilter.FILES))
        }
    }

    @Test fun allocationFreeMimeGrammarMatchesPreviousPolicyExactly() {
        val old = Regex("[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+-]+")
        fun check(mime: String) {
            val expected = mime.length in 3..256 && old.matches(mime) &&
                !mime.equals("vnd.android.document/directory",ignoreCase=true)
            assertEquals(expected,ExportPolicy.validMime(mime))
        }
        // Exhaust every UTF-16 unit in both token positions. Include the
        // surrogate/control cases rather than relaxing the original grammar.
        for (n in 0..65535) {
            val c = n.toChar()
            check("a${c}/b")
            check("a/b${c}")
        }
        for (mime in listOf("","a","/","a/","/b","a//b","a/b/c",
            "VND.ANDROID.DOCUMENT/DIRECTORY","a/"+ "b".repeat(254),
            "a/"+ "b".repeat(255),"a/b\n","a/b; charset=UTF-8")) check(mime)
        val random = kotlin.random.Random(2026)
        val alphabet = "AZaz09!#$&^_.+-/ ;\n"
        repeat(2048) {
            check(buildString { repeat(random.nextInt(0,270)) {
                append(alphabet[random.nextInt(alphabet.length)])
            } })
        }
    }

    @Test fun metadataOrderingDoesNotTrustFolderSizesInvalidMimeOrZeroDates() {
        val a=e("a","A",true,size=100,modified=0)
        val b=e("b","B",true,size=1,modified=2)
        val known=e("known","Known",size=10,modified=1)
        val invalid=DirectoryEntry("invalid","A invalid","bad mime",999,0)
        val unknown=DirectoryEntry("unknown","B unknown",null,888,null)
        val zero=e("zero","Zero",size=0,modified=0)
        val rows=listOf(unknown,b,invalid,known,zero,a)
        assertEquals(listOf(a,b,zero,known,invalid,unknown),view(rows,order=EntryOrder.SIZE_ASC))
        assertEquals(listOf(a,b,known,zero,invalid,unknown),view(rows,order=EntryOrder.SIZE_DESC))
        for (order in listOf(EntryOrder.MODIFIED_ASC,EntryOrder.MODIFIED_DESC))
            assertEquals(listOf(b,a,known,invalid,unknown,zero),view(rows,order=order))
    }
}
