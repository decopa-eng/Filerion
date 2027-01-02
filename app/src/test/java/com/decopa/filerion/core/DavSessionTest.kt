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
    private val xml = """<d:multistatus xmlns:d="DAV:"><d:response><d:href>/share/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response><d:response><d:href>/share/a</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>3</d:getcontentlength><d:getetag>"v1"</d:getetag></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>""".toByteArray()
    private fun response(req: DavFileRequest): DavFileResponse = object : DavFileResponse {
        override val uri = req.uri
        override val status = 200
        override val contentLength = 3L
        override val contentEncoding: String? = null
        override val contentRange: String? = null
        override val entityTag: String? = "\"v1\""
        override fun openBody() = ByteArrayInputStream("abc".toByteArray())
        override fun close() = Unit
    }
    private fun session(stager: PrivateCopyStager = PrivateCopyStager(temp.newFolder().toPath()),
                        listing: DavPropfindTransport = DavPropfindTransport { req,_ ->
                            DavPropfindResponse(req.uri,207,"application/xml",xml)
                        }, file: DavFileTransport = DavFileTransport { req,_ -> response(req) },
                        authMode: DavAuthMode = DavAuthMode.ANONYMOUS,
                        live: () -> Boolean = { true }) =
        requireNotNull(DavSession.start(ep,listOf("share"),DavFolderClient(listing),DavFileImporter(file,stager),authMode,live))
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
        },authMode=DavAuthMode.BASIC)
        val w = requireNotNull(s.refresh())
        assertTrue(w.run { throw IOException("private password") })
        assertEquals(DavSession.Status.FAILED,s.finish(w)?.status)
        assertEquals(0,calls.get())
        val next = requireNotNull(s.refresh())
        assertTrue(next.runBasic("u".toCharArray(),"p".toCharArray()))
        assertEquals(DavSession.Status.FAILED,s.finish(next)?.status)
        assertEquals(1,calls.get())
    }

    @Test fun credentialFactoryConsumedExactlyOnceAndClosed() {
        val calls = AtomicInteger()
        val cred = requireNotNull(DavBasicCredential.create(ep,listOf("share"),"u".toCharArray(),"p".toCharArray()))
        val s = session(listing=DavPropfindTransport { req,_ ->
            assertEquals("Basic dTpw",req.takeBasicAuthorization())
            DavPropfindResponse(req.uri,207,"application/xml",xml)
        },authMode=DavAuthMode.BASIC)
        val w = requireNotNull(s.refresh())
        assertTrue(w.run { calls.incrementAndGet(); cred })
        assertFalse(w.run { error("Must not call again") })
        assertEquals(1,calls.get())
        assertFalse(cred.tryClaim())
        assertEquals(DavSession.Status.LISTED,s.finish(w)?.status)
    }

    @Test fun basicSessionCannotSilentlyDowngradeToAnonymous() {
        val calls = AtomicInteger()
        val s = session(listing=DavPropfindTransport { _,_ -> calls.incrementAndGet(); error("Must not connect") },
            authMode=DavAuthMode.BASIC)
        val w = requireNotNull(s.refresh())
        assertEquals(DavAuthMode.BASIC,w.authMode)
        assertTrue(w.run())
        assertEquals(DavSession.Status.FAILED,s.finish(w)?.status)
        assertNull(s.current)
        assertEquals(0,calls.get())
    }

    @Test fun anonymousSessionRejectsCredentialFactoryWithoutInvokingIt() {
        val calls = AtomicInteger()
        val s = session(listing=DavPropfindTransport { _,_ -> calls.incrementAndGet(); error("Must not connect") })
        val w = requireNotNull(s.refresh())
        assertTrue(w.run { calls.incrementAndGet(); error("Must not create credential") })
        assertEquals(DavSession.Status.FAILED,s.finish(w)?.status)
        assertEquals(0,calls.get())
    }

    @Test fun basicWorkBindsFolderAndFileAndClearsInput() {
        val user = "u".toCharArray()
        val pass = "p".toCharArray()
        val s = session(listing=DavPropfindTransport { req,_ ->
            assertArrayEquals(charArrayOf('\u0000'),user)
            assertArrayEquals(charArrayOf('\u0000'),pass)
            assertEquals("Basic dTpw",req.takeBasicAuthorization())
            DavPropfindResponse(req.uri,207,"application/xml",xml)
        },file=DavFileTransport { req,_ ->
            assertEquals("Basic dTpw",req.takeBasicAuthorization())
            response(req)
        },authMode=DavAuthMode.BASIC)
        val w = requireNotNull(s.refresh())
        assertEquals("https://nas.example/share/",w.target.toASCIIString())
        assertTrue(w.runBasic(user,pass))
        assertArrayEquals(charArrayOf('\u0000'),user)
        assertArrayEquals(charArrayOf('\u0000'),pass)
        assertEquals(DavSession.Status.LISTED,s.finish(w)?.status)
        val view = requireNotNull(s.current)
        val file = requireNotNull(s.stage(view,view.listing.entries.single()))
        assertEquals("https://nas.example/share/a",file.target.toASCIIString())
        assertEquals("DavSession.Work(redacted)",file.toString())
        assertTrue(file.runBasic("u".toCharArray(),"p".toCharArray()))
        assertEquals(DavSession.Status.STAGED,s.finish(file)?.status)
    }

    @Test fun invalidCancelledAndDuplicateBasicDispatchClearInputs() {
        val s = session(listing=DavPropfindTransport { _,_ -> error("Must not connect") },
            authMode=DavAuthMode.BASIC)
        fun cleared(w: DavSession.Work, expected: Boolean) {
            val user = "u:invalid".toCharArray()
            val pass = "secret".toCharArray()
            assertEquals(expected,w.runBasic(user,pass))
            assertTrue(user.all { it == '\u0000' })
            assertTrue(pass.all { it == '\u0000' })
        }
        val first = requireNotNull(s.refresh())
        cleared(first,true)
        assertEquals(DavSession.Status.FAILED,s.finish(first)?.status)
        cleared(first,false)
        val next = requireNotNull(s.refresh())
        assertTrue(s.cancel())
        cleared(next,true)
        assertEquals(DavSession.Status.CANCELLED,s.finish(next)?.status)
    }

    @Test fun basicAccountChangeRetiresOldListingBeforeCredentialTransmission() {
        var calls = 0
        val s = session(listing=DavPropfindTransport { req,_ ->
            calls++
            assertEquals("Basic dTpw",req.takeBasicAuthorization())
            DavPropfindResponse(req.uri,207,"application/xml",xml)
        },file=DavFileTransport { _,_ -> fail("Changed account reached transport"); error("Unexpected") },
            authMode=DavAuthMode.BASIC)
        val initial = requireNotNull(s.refresh())
        initial.runBasic("u".toCharArray(),"p".toCharArray())
        assertEquals(DavSession.Status.LISTED,s.finish(initial)?.status)
        val view = requireNotNull(s.current)
        val work = requireNotNull(s.stage(view,view.listing.entries.single()))
        val user = "another".toCharArray()
        val password = "secret".toCharArray()
        assertTrue(work.runBasic(user,password))
        assertEquals(DavSession.Status.CANCELLED,s.finish(work)?.status)
        assertTrue(user.all { it == '\u0000' })
        assertTrue(password.all { it == '\u0000' })
        assertEquals(1,calls)
        assertNull(s.current)
        assertNull(s.refresh())
        assertFalse(s.canStage(view,view.listing.entries.single()))
        s.close()
    }

    @Test fun liveAuthorityLossIsStickyBeforeDuringAndAfterWorker() {
        var granted = true
        var calls = 0
        val s = session(authMode=DavAuthMode.BASIC,live={ granted },
            listing=DavPropfindTransport { _,_ -> calls++; error("Unexpected network") })
        val work = requireNotNull(s.refresh())
        granted = false
        assertTrue(work.run { error("Credential factory must not execute") })
        granted = true
        assertEquals(DavSession.Status.CANCELLED,s.finish(work)?.status)
        assertEquals(0,calls)
        assertNull(s.refresh())
        val during = session(live={ granted },listing=DavPropfindTransport { req,stopped ->
            granted = false
            assertTrue(stopped())
            granted = true
            assertTrue(stopped())
            DavPropfindResponse(req.uri,207,"application/xml",xml)
        })
        val inflight = requireNotNull(during.refresh())
        assertTrue(inflight.run())
        assertEquals(DavSession.Status.CANCELLED,during.finish(inflight)?.status)
        assertNull(during.current)
        assertNull(during.refresh())
        val after = session(live={ granted })
        val completed = requireNotNull(after.refresh())
        assertTrue(completed.run())
        granted = false
        assertEquals(DavSession.Status.CANCELLED,after.finish(completed)?.status)
        granted = true
        assertNull(after.current)
        assertNull(after.refresh())
        // Explicit new session only; permission restoration cannot revive old authority.
        assertNotNull(session(live={ granted }).refresh())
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
    @Test fun partialMultistatusCannotAuthorizeReadUntilFreshCompleteListing() {
        val partial = xml.toString(Charsets.UTF_8).replace("</d:multistatus>",
            "<d:response><d:href>/share/denied</d:href><d:status>HTTP/1.1 403 Forbidden</d:status></d:response></d:multistatus>").toByteArray()
        var complete = false
        var reads = 0
        val s = session(listing=DavPropfindTransport { req,_ ->
            DavPropfindResponse(req.uri,207,"application/xml",if (complete) xml else partial)
        },file=DavFileTransport { req,_ -> reads++; response(req) })
        val first = loaded(s)
        assertFalse(first.listing.complete)
        assertEquals(1,first.listing.failed)
        assertNull(s.stage(first,first.listing.entries.single()))
        assertEquals(0,reads)
        complete = true
        val fresh = loaded(s)
        assertTrue(fresh.listing.complete)
        assertNull(s.stage(first,first.listing.entries.single()))
        val work = requireNotNull(s.stage(fresh,fresh.listing.entries.single()))
        assertTrue(work.run())
        assertEquals(DavSession.Status.STAGED,s.finish(work)?.status)
        assertEquals(1,reads)
    }

    @Test fun deliveredDavReceiptSupportsOnlyFreshVerifiedLocalRecoveryExport() {
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        var networkReads = 0
        val s = session(stager,file=DavFileTransport { req,_ ->
            networkReads++
            response(req)
        })
        val listing = loaded(s)
        val work = requireNotNull(s.stage(listing,listing.listing.entries.single()))
        assertTrue(work.run())
        val completion = requireNotNull(s.finish(work))
        assertEquals(DavSession.Status.STAGED,completion.status)
        val receipt = requireNotNull(completion.receipt)
        val id = receipt.operationId
        assertEquals(work.operationId,id)
        assertNull(s.finish(work))
        s.close()

        val target = object : NewDocumentTarget {
            override val fingerprint = "a".repeat(64)
            val bytes = java.io.ByteArrayOutputStream()
            var writes = 0
            override fun checkEmpty() {
                if (bytes.size() != 0) throw IOException("Target not empty")
            }
            override fun openOutput(): java.io.OutputStream {
                writes++
                return bytes
            }
            override fun openRead(): java.io.InputStream =
                ByteArrayInputStream(bytes.toByteArray())
            override fun checkAfter(expectedBytes: Long) {
                if (bytes.size().toLong() != expectedBytes) throw IOException("Target size mismatch")
            }
        }
        fun reject(action: () -> Unit) {
            try { action(); fail("Unexpected export") } catch (_: IOException) {}
        }
        // Same-size modification after the remote stage cannot authorize output.
        val stage = root.resolve("$id.stage")
        java.nio.file.Files.write(stage,"abd".toByteArray())
        reject { stager.revalidate(id) }
        reject { stager.exportNewDocument(receipt,target) }
        assertEquals(0,target.writes)
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(id)?.progress?.phase)
        java.nio.file.Files.write(stage,"abc".toByteArray())
        val fresh = stager.revalidate(id)
        assertEquals(receipt,fresh)
        val exported = stager.exportNewDocument(fresh,target)
        assertEquals(id,exported.operationId)
        assertEquals(receipt.evidence,exported.evidence)
        assertArrayEquals("abc".toByteArray(),target.bytes.toByteArray())
        assertEquals(CopyPhase.COMMITTED,stager.checkpoint(id)?.progress?.phase)
        reject { stager.exportNewDocument(fresh,target) }
        assertEquals(1,target.writes)
        assertEquals(1,networkReads)
    }

}
