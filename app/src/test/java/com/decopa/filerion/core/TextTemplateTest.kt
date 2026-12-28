package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class TextTemplateTest {
    @Test fun fixedTemplatesExposeOnlyExactInertPreviewBytesAndPortableNames() {
        val expected = listOf(Triple("new.txt","text/plain",""),
            Triple("new.md","text/markdown","# Title\n"),
            Triple("new.json","application/json","{}\n"))
        assertEquals(expected.size,TextTemplate.entries.size)
        for ((template,value) in TextTemplate.entries.zip(expected)) {
            assertEquals(value.first,template.suggestedName)
            assertEquals(value.second,template.mime)
            assertEquals(value.third,template.content)
            assertNull(DestinationNamePolicy.rejection(template.suggestedName))
            val bytes = value.third.toByteArray(Charsets.UTF_8)
            assertEquals(bytes.size.toLong(),template.bytes)
            assertArrayEquals(bytes,template.open().use { it.readBytes() })
            assertArrayEquals(bytes,template.open().use { it.readBytes() })
        }
    }
}
