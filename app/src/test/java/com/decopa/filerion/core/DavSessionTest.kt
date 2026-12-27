package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DavSessionTest {
    @get:Rule val temp = TemporaryFolder()
    private val ep = requireNotNull(HttpsEndpoint.parse("https://nas.example"))
    private val xml = """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/share/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response><d:response><d:href>/share/a</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>3</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>""".toByteArray()
    private fun response(req: DavFileRequest): DavFileResponse = object : DavFileResponse {
        override val uri = req.uri
        override val status = 200
        override val contentLength = 3L
        override val contentEncoding: String? = null
        override val contentRange: String? = null
        override fun openBody() = ByteArrayInputStream("abc".toByteArray())
        override fun close() = Unit
    }
    private fun session(stager: PrivateCopyStager = PrivateCopyStager(temp.newFolder().toPath()),
                        listing: DavPropfindTransport = DavPropfindTransport { req,_ ->
                            DavPropfindResponse(req.uri,207,"application/xml",xml)
                        }, file: DavFileTransport = DavFileTransport { req,_ -> response(req) }) =
        requireNotNull(DavSession.start(ep,listOf("share"),DavFolderClient(listing),DavFileImporter(file,stager)))
    private fun loaded(s: DavSession): DavNavigation.View {
        val w = requireNotNull(s.refresh())
        assertTrue(w.run())
        assertEquals(DavSession.Status.LISTED,s.finish(w)?.status)
        return requireNotNull(s.current)
    }

    @Test fun oneOutstandingTaskAndOneWorkerExecution() {
        val calls = AtomicInteger()
        val s = session(listing=DavPropfindTransport { req,_ ->
            calls.incrementAndGet()
            DavPropfindResponse(req.uri,207,"application/xml",xml)
        })
        val w = requireNotNull(s.refresh())
        assertTrue(s.busy)
        assertNull(s.refresh())
        assertNull(s.finish(w))
        assertTrue(w.run())
        assertFalse(w.run())
        assertNull(s.refresh())
        assertEquals(DavSession.Status.LISTED,s.finish(w)?.status)
        assertEquals(1,calls.get())
        assertFalse(s.busy)
        assertNull(s.finish(w))
    }

    @Test fun cancellationBeforeRunDoesNotInvokeCredentialFactoryOrTransport() {
        val s = session(listing=DavPropfindTransport { _,_ -> error("Must not call") })
        val w = requireNotNull(s.refresh())
        assertTrue(s.cancel())
        assertTrue(s.cancelling)
        assertNull(s.refresh())
        assertTrue(w.run { error("Must not obtain credential") })
        assertEquals(DavSession.Status.CANCELLED,s.finish(w)?.status)
        assertFalse(s.busy)
        assertNull(s.current)
        assertFalse(s.cancel())
    }

    @Test fun rejectedExecutorCanAbandonOnlyNeverStartedTicket() {
        val s = session()
        val w = requireNotNull(s.refresh())
        assertEquals(DavSession.Status.CANCELLED,s.abandon(w)?.status)
        assertFalse(w.run())
        val next = requireNotNull(s.refresh())
        assertTrue(next.run())
        assertNull(s.abandon(next))
        assertEquals(DavSession.Status.LISTED,s.finish(next)?.status)
    }

    @Test fun lateListingCancellationWinsAndOtherSessionCannotFinish() {
        val a = session()
        val b = session()
        val w = requireNotNull(a.refresh())
        val other = requireNotNull(b.refresh())
        assertTrue(w.run())
        assertNull(b.finish(w))
        assertTrue(a.cancel())
        assertEquals(DavSession.Status.CANCELLED,a.finish(w)?.status)
        assertNull(a.current)
        assertTrue(b.busy)
        assertNotNull(b.abandon(other))
    }

    @Test fun stagedReceiptAndProgressOnlyDeliveredOnce() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val s = session(stager)
        val v = loaded(s)
        val row = v.listing.entries.single()
        assertTrue(s.canStage(v,row))
        assertFalse(s.canStage(v,row.copy()))
        val w = requireNotNull(s.stage(v,row))
        assertFalse(s.canStage(v,row))
        assertNull(s.stage(v,row))
        assertNull(s.refresh())
        assertTrue(w.run())
        assertEquals(3L,w.progress?.bytes)
        val done = requireNotNull(s.finish(w))
        assertEquals(DavSession.Status.STAGED,done.status)
        assertEquals(w.operationId,done.operationId)
        assertEquals(3L,done.receipt?.evidence?.bytes)
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(requireNotNull(w.operationId))?.progress?.phase)
        assertNull(s.finish(w))
    }

    @Test fun lateStageCancellationRetainsRecoveryWithoutReceipt() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val s = session(stager)
        val v = loaded(s)
        val w = requireNotNull(s.stage(v,v.listing.entries.single()))
        assertTrue(w.run())
        assertTrue(s.cancel())
        val done = requireNotNull(s.finish(w))
        assertEquals(DavSession.Status.CANCELLED,done.status)
        assertEquals(w.operationId,done.operationId)
        assertNull(done.receipt)
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(requireNotNull(w.operationId))?.progress?.phase)
    }

    @Test fun staleViewAndClosedSessionCannotStartOrDeliver() {
        val s = session()
        val old = loaded(s)
        val current = loaded(s)
        assertNull(s.stage(old,old.listing.entries.single()))
        val w = requireNotNull(s.stage(current,current.listing.entries.single()))
        s.close()
        assertTrue(w.cancelled)
        assertTrue(w.run())
        assertNull(s.finish(w))
        assertNull(s.refresh())
        assertNull(s.current)
        assertFalse(s.busy)
    }

    @Test fun transportAndCredentialFailureNeverFallbackToAnonymous() {
        val calls = AtomicInteger()
        val s = session(listing=DavPropfindTransport { _,_ ->
            calls.incrementAndGet()
            throw IOException("private URL")
        })
        val w = requireNotNull(s.refresh())
        assertTrue(w.run { throw IOException("private password") })
        assertEquals(DavSession.Status.FAILED,s.finish(w)?.status)
        assertEquals(0,calls.get())
        val next = requireNotNull(s.refresh())
        assertTrue(next.run())
        assertEquals(DavSession.Status.FAILED,s.finish(next)?.status)
        assertEquals(1,calls.get())
    }

    @Test fun credentialFactoryConsumedExactlyOnceAndClosed() {
        val calls = AtomicInteger()
        val cred = requireNotNull(DavBasicCredential.create(ep,listOf("share"),"u".toCharArray(),"p".toCharArray()))
        val s = session(listing=DavPropfindTransport { req,_ ->
            assertEquals("Basic dTpw",req.takeBasicAuthorization())
            DavPropfindResponse(req.uri,207,"application/xml",xml)
        })
        val w = requireNotNull(s.refresh())
        assertTrue(w.run { calls.incrementAndGet(); cred })
        assertFalse(w.run { error("Must not call again") })
        assertEquals(1,calls.get())
        assertFalse(cred.tryClaim())
        assertEquals(DavSession.Status.LISTED,s.finish(w)?.status)
    }

    @Test fun runningCancellationKeepsSlotUntilWorkerReturns() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val s = session(listing=DavPropfindTransport { req,_ ->
            entered.countDown()
            check(release.await(5,TimeUnit.SECONDS))
            DavPropfindResponse(req.uri,207,"application/xml",xml)
        })
        val w = requireNotNull(s.refresh())
        val thread = Thread { w.run() }.apply { isDaemon=true; start() }
        try {
            assertTrue(entered.await(5,TimeUnit.SECONDS))
            assertTrue(s.cancel())
            assertNull(s.refresh())
            assertNull(s.finish(w))
            assertNull(s.abandon(w))
        } finally {
            release.countDown()
            thread.join(5000)
        }
        assertFalse(thread.isAlive)
        assertEquals(DavSession.Status.CANCELLED,s.finish(w)?.status)
        assertFalse(s.busy)
        assertNotNull(s.refresh())
    }
}
