package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class DavConnectionSpecTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun originAndRawUnicodeRootAreCanonicalized() {
        val spec = requireNotNull(DavConnectionSpec.create("HTTPS://NAS.EXAMPLE:443","/Türkçe dosya/alt/",DavAuthMode.BASIC))
        assertEquals(listOf("Türkçe dosya","alt"),spec.root)
        assertEquals("https://nas.example/T%C3%BCrk%C3%A7e%20dosya/alt/",spec.rootUri.toASCIIString())
        assertEquals(DavAuthMode.BASIC,spec.authMode)
        assertEquals("DavConnectionSpec(redacted)",spec.toString())
    }

    @Test fun serverOriginCannotContainCredentialsPathOrToken() {
        for (value in listOf("http://nas.example","https://u:p@nas.example",
            "https://nas.example/root","https://nas.example?token=x",
            "https://nas.example#fragment"," https://nas.example","https://nas.example:0"))
            assertNull(DavConnectionSpec.create(value,"/",DavAuthMode.ANONYMOUS))
    }

    @Test fun rawPathRejectsTraversalEmptySegmentsAndEncodedInput() {
        for (path in listOf("","root","//","/a//","//a","/a//b","/../a","/./a",
            "/%2e%2e","/a%20b","/a\\b","/a?b","/a\u0000b","/a/..",
            "/"+"a".repeat(256),"/"+List(33){"a"}.joinToString("/")))
            assertNull(path,DavConnectionSpec.create("https://nas.example",path,DavAuthMode.BASIC))
    }

    @Test fun rootAndExplicitPortAndDepthBoundary() {
        val spec = requireNotNull(DavConnectionSpec.create("https://127.0.0.1:8443","/",DavAuthMode.ANONYMOUS))
        assertTrue(spec.root.isEmpty())
        assertEquals("https://127.0.0.1:8443/",spec.rootUri.toASCIIString())
        assertNotNull(DavConnectionSpec.create("https://nas.example","/"+List(32){"a"}.joinToString("/"),DavAuthMode.BASIC))
    }

    @Test fun rootSnapshotCannotBeMutatedAndSessionDoesNotConnectOnCreation() {
        val spec = requireNotNull(DavConnectionSpec.create("https://nas.example","/share",DavAuthMode.BASIC))
        try {
            (spec.root as MutableList<String>)[0] = "other"
            fail("Mutable root")
        } catch (_: UnsupportedOperationException) {}
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val s = requireNotNull(DavSession.start(spec,DavFolderClient { _,_ -> error("Unexpected network") },
            DavFileImporter({ _,_ -> error("Unexpected network") },stager)))
        assertFalse(s.busy)
        assertNull(s.current)
        val work = requireNotNull(s.refresh())
        assertEquals(spec.rootUri,work.target)
        assertEquals(DavAuthMode.BASIC,work.authMode)
        assertNotNull(s.abandon(work))
    }
}
