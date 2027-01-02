package com.decopa.filerion.core

import java.net.URI
import org.junit.Assert.*
import org.junit.Test

class DavNavigationTest {
    private val ep = requireNotNull(HttpsEndpoint.parse("https://nas.example:8443"))
    private fun nav(root: List<String> = listOf("share")) = requireNotNull(DavNavigation.start(ep,root))
    private fun row(path: List<String>, name: String, folder: Boolean = true, bytes: Long? = if (folder) null else 3L) =
        DavEntry(name,folder,bytes,requireNotNull(ep.resource(path+name,folder)),if (folder) null else "\"v1\"")
    private fun result(load: DavNavigation.Load, vararg rows: DavEntry, failed: Int = 0) =
        DavNavigation.Loaded(load,DavListing(rows.toList(),failed))
    private fun refresh(n: DavNavigation, vararg rows: DavEntry): DavNavigation.View {
        val load = requireNotNull(n.refresh())
        assertTrue(n.accept(result(load,*rows)))
        return requireNotNull(n.current)
    }

    @Test fun fixedRootAndObservedChildNavigation() {
        val n = nav()
        val child = row(listOf("share"),"folder")
        val view = refresh(n,child)
        val ticket = requireNotNull(n.enter(view,child))
        assertEquals(listOf("share","folder"),ticket.path)
        assertEquals(0,n.depth)
        assertTrue(n.loading)
        assertNull(n.current)
        assertTrue(n.accept(result(ticket)))
        assertEquals(1,n.depth)
        assertEquals(ticket.path,n.current?.path)
        val up = requireNotNull(n.up())
        assertEquals(listOf("share"),up.path)
        assertTrue(n.accept(result(up)))
        assertNull(n.up())
        assertNull(n.ancestor(-1))
    }

    @Test fun staleViewAndCopiedEntryCannotNavigate() {
        val n = nav()
        val child = row(listOf("share"),"folder")
        val old = refresh(n,child)
        val current = refresh(n,child)
        assertNull(n.enter(old,child))
        assertNull(n.enter(current,child.copy()))
        assertNotNull(n.enter(current,child))
    }

    @Test fun supersededAndDuplicateResultsIgnored() {
        val n = nav()
        val old = requireNotNull(n.refresh())
        val recent = requireNotNull(n.refresh())
        assertFalse(n.accept(result(old)))
        assertFalse(n.fail(old))
        assertTrue(n.loading)
        assertTrue(n.accept(result(recent)))
        val view = n.current
        assertFalse(n.accept(result(recent)))
        assertSame(view,n.current)
    }

    @Test fun failedChildRetainsConfirmedParentButInvalidatesSelection() {
        val n = nav()
        val child = row(listOf("share"),"folder")
        val view = refresh(n,child)
        val load = requireNotNull(n.enter(view,child))
        assertTrue(n.fail(load))
        assertEquals(0,n.depth)
        assertNull(n.current)
        assertFalse(n.loading)
        assertNull(n.enter(view,child))
        assertEquals(listOf("share"),n.refresh()?.path)
    }

    @Test fun differentSessionCannotPublishEvenAtSameOriginAndPath() {
        val a = nav()
        val b = nav()
        val ta = requireNotNull(a.refresh())
        val tb = requireNotNull(b.refresh())
        assertFalse(a.accept(result(tb)))
        assertFalse(a.fail(tb))
        assertTrue(a.accept(result(ta)))
        assertTrue(b.accept(result(tb)))
    }

    @Test fun rootAndPublishedListsDefensivelyCopied() {
        val path = mutableListOf("share")
        val n = nav(path)
        path[0] = "other"
        val load = requireNotNull(n.refresh())
        val rows = mutableListOf(row(listOf("share"),"file",false))
        assertEquals(listOf("share"),load.path)
        assertTrue(n.accept(DavNavigation.Loaded(load,DavListing(rows,0))))
        rows.clear()
        assertEquals(1,n.current?.listing?.entries?.size)
        try {
            (load.path as MutableList<String>)[0] = "other"
            fail("Mutable ticket")
        } catch (_: UnsupportedOperationException) {}
        try {
            (requireNotNull(n.current).listing.entries as MutableList<DavEntry>).clear()
            fail("Mutable view")
        } catch (_: UnsupportedOperationException) {}
    }

    @Test fun invalidListingsFailClosed() {
        val n = nav()
        val good = row(listOf("share"),"a",false)
        for (bad in listOf(
            DavListing(listOf(good.copy(resource=URI("https://other.example/share/a"))),0),
            DavListing(listOf(good.copy(resource=URI("https://nas.example:8443/out/a"))),0),
            DavListing(listOf(good,good.copy()),0),
            DavListing(listOf(good,row(listOf("share"),"A",false)),0),
            DavListing(listOf(good.copy(bytes=-1)),0),
            DavListing(listOf(row(listOf("share"),"dir",true,1)),0),
            DavListing(listOf(good),512),DavListing(emptyList(),-1))) {
            val load = requireNotNull(n.refresh())
            assertFalse(n.accept(DavNavigation.Loaded(load,bad)))
            assertNull(n.current)
            assertFalse(n.loading)
        }
    }

    @Test fun partialListIsDisplayOnlyUntilCompleteRefresh() {
        val n = nav()
        val good = row(listOf("share"),"a",false)
        val unknown = row(listOf("share"),"b",false,null)
        val tooLarge = row(listOf("share"),"c",false,DavFileImporter.MAX_BYTES+1)
        val folder = row(listOf("share"),"dir")
        val load = requireNotNull(n.refresh())
        assertTrue(n.accept(result(load,good,unknown,tooLarge,folder,failed=2)))
        val v = requireNotNull(n.current)
        assertFalse(v.listing.complete)
        assertFalse(n.canRead(v,good))
        assertFalse(n.canRead(v,good.copy()))
        assertFalse(n.canRead(v,unknown))
        assertFalse(n.canRead(v,tooLarge))
        assertFalse(n.canRead(v,folder))
        assertNull(n.enter(v,good))
        assertNull(n.enter(v,folder))
        val complete = refresh(n,good,unknown,tooLarge,folder)
        assertTrue(complete.listing.complete)
        assertFalse(n.canRead(v,good))
        assertTrue(n.canRead(complete,good))
        assertFalse(n.canRead(complete,unknown))
        assertNotNull(n.enter(complete,folder))
    }

    @Test fun invalidRootsAndDepthBoundaryRejected() {
        assertNull(DavNavigation.start(ep,listOf("..")))
        assertNull(DavNavigation.start(ep,List(33) {"a"}))
        val n = nav(List(32) {"a"})
        val ticket = requireNotNull(n.refresh())
        assertTrue(n.accept(result(ticket)))
        assertEquals(0,n.depth)
        assertNull(n.up())
    }

    @Test fun closedSessionRejectsAllFutureResults() {
        val n = nav()
        val load = requireNotNull(n.refresh())
        n.close()
        n.close()
        assertFalse(n.accept(result(load)))
        assertFalse(n.fail(load))
        assertNull(n.refresh())
        assertNull(n.current)
        assertFalse(n.loading)
    }

    @Test fun workerUsesExactTicketPathAndReturnsBoundResult() {
        val n = nav()
        val load = requireNotNull(n.refresh())
        val xml = """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/share/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>""".toByteArray()
        val loaded = load.read(DavFolderClient { req,_ ->
            assertEquals("https://nas.example:8443/share/",req.uri.toASCIIString())
            DavPropfindResponse(req.uri,207,"application/xml",xml)
        })
        assertTrue(n.accept(loaded))
        assertTrue(requireNotNull(n.current).listing.complete)
    }

    @Test fun breadcrumbCannotEscapeRootOrJumpForward() {
        val n = nav()
        val a = row(listOf("share"),"a")
        val first = refresh(n,a)
        val t = requireNotNull(n.enter(first,a))
        val b = row(listOf("share","a"),"b")
        assertTrue(n.accept(result(t,b)))
        val u = requireNotNull(n.enter(requireNotNull(n.current),b))
        assertTrue(n.accept(result(u)))
        assertEquals(2,n.depth)
        assertNull(n.ancestor(3))
        assertNull(n.ancestor(2))
        assertNull(n.ancestor(-1))
        val root = requireNotNull(n.ancestor(0))
        assertEquals(listOf("share"),root.path)
        assertTrue(n.accept(result(root)))
        assertEquals(0,n.depth)
    }
}
