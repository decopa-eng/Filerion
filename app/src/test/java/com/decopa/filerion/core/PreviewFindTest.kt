package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class PreviewFindTest {
    @Test fun literalOffsetsMatchDisplayedUnicodeAndDoNotInferWholeFileCoverage() {
        val preview = TextPreview("😀[a] [a] [A] aaaa",true)
        val result = requireNotNull(PreviewFind.find(preview,"[a]"))
        assertEquals(2,result.count)
        assertEquals(listOf(PreviewFind.Hit(2,5),PreviewFind.Hit(6,9)),result.highlights)
        assertTrue(result.partial)
        assertEquals(1,PreviewFind.find(preview,"😀")?.count)
        assertEquals(2,PreviewFind.find(preview,"aa")?.count)
        val absent = requireNotNull(PreviewFind.find(preview,"not displayed"))
        assertEquals(0,absent.count)
        assertTrue(absent.partial)
        assertFalse(requireNotNull(PreviewFind.find(TextPreview("",false),"a")).partial)
    }

    @Test fun boundedHighlightsKeepExactCountAndRejectInvalidQueries() {
        val preview = TextPreview("x".repeat(PlainTextPreview.MAX_CHARS),false)
        val result = requireNotNull(PreviewFind.find(preview,"x"))
        assertEquals(PlainTextPreview.MAX_CHARS,result.count)
        assertEquals(PreviewFind.MAX_HIGHLIGHTS,result.highlights.size)
        assertEquals(PreviewFind.Hit(127,128),result.highlights.last())
        for (bad in listOf("","x".repeat(EntryView.MAX_QUERY_CHARS+1),
            "\uD800","\uDC00","\uD800x","x\u0000")) assertNull(PreviewFind.find(preview,bad))
        assertNull(PreviewFind.find(TextPreview(preview.text+"x",true),"x"))
        val section = TextPreview("x".repeat(32768),true)
        val sectionResult = requireNotNull(PreviewFind.findSection(section,"x"))
        assertEquals(32768,sectionResult.count)
        assertEquals(128,sectionResult.highlights.size)
        assertTrue(sectionResult.partial)
        assertNull(PreviewFind.find(section,"x"))
        assertNull(PreviewFind.findSection(TextPreview(section.text+"x",true),"x"))
        assertNull(PreviewFind.findSection(section,"\u0000"))
        assertEquals(1,PreviewFind.find(TextPreview(" ".repeat(256),false)," ".repeat(256))?.count)
    }
}
