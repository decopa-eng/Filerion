package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DavFileImporterTest {
    @get:Rule val temp = TemporaryFolder()
    private val endpoint = requireNotNull(HttpsEndpoint.parse("https://nas.example"))
    private val parent = listOf("root")
    private val target = requireNotNull(endpoint.resource(parent+"file",false))
    private val entry = DavEntry("file",false,3,target,"\"v1\"")
    private val snapshot = DavListing(listOf(entry),0)
    private val id = UUID.fromString("11111111-2222-3333-4444-555555555555")
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }

    private class Reply(override val uri: URI, override val status: Int = 200,
                        override val contentLength: Long? = 3,
                        override val contentEncoding: String? = null,
                        override val contentRange: String? = null,
                        private val bytes: ByteArray = "abc".toByteArray(),
                        override val entityTag: String? = "\"v1\"") : DavFileResponse {
        var opens = 0
        var closes = 0
        var bodyClosed = false
        var closeFailure = false
        var onClose: (() -> Unit)? = null
        var stream: InputStream? = null
        override fun openBody(): InputStream {
            opens++
            check(opens == 1)
            return stream ?: object : ByteArrayInputStream(bytes) {
                override fun close() { bodyClosed = true; super.close() }
            }
        }
        override fun close() {
            closes++
            onClose?.invoke()
            if (closeFailure) throw IOException("private server details")
        }
    }
    private fun phase(stager: PrivateCopyStager) = stager.checkpoint(id)?.progress?.phase
    private fun credential() = requireNotNull(DavBasicCredential.createForFile(
        endpoint,parent+"file","user".toCharArray(),"pass".toCharArray()))

    @Test fun copiesRealPrivateBytesAndClosesBeforeVerified() {
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val reply = Reply(target)
        reply.onClose = { assertEquals(CopyPhase.STAGING,phase(stager)); assertTrue(reply.bodyClosed) }
        val receipt = DavFileImporter({ req,_ ->
            assertEquals(target,req.uri)
            assertEquals("GET",req.method)
            assertEquals("identity",req.acceptEncoding)
            assertEquals(3L,req.expectedBytes)
            assertNull(req.takeBasicAuthorization())
            reply
        },stager).stage(endpoint,parent,snapshot,entry,id)
        assertEquals(CopyPhase.VERIFIED,phase(stager))
        assertEquals(3L,receipt.evidence.bytes)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",receipt.evidence.sha256)
        assertArrayEquals("abc".toByteArray(),Files.readAllBytes(root.resolve("$id.stage")))
        assertFalse(Files.exists(root.resolve("$id.published")))
        assertEquals(1,reply.opens)
        assertEquals(1,reply.closes)
        assertTrue(reply.bodyClosed)
    }

    @Test fun unobservedAndDuplicateRowsAndWrongParentNeverOpen() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val importer = DavFileImporter({ _,_ -> error("Must not open") },stager)
        reject { importer.stage(endpoint,parent,snapshot,entry.copy(),id) }
        reject { importer.stage(endpoint,parent,DavListing(listOf(entry,entry.copy()),0),entry,id) }
        reject { importer.stage(endpoint,listOf("other"),snapshot,entry,id) }
        reject { importer.stage(endpoint,parent,DavListing(listOf(entry,entry.copy(name="FILE",resource=requireNotNull(endpoint.resource(parent+"FILE",false)))),0),entry,id) }
        reject { importer.stage(endpoint,parent,DavListing(listOf(entry),512),entry,id) }
        assertNull(phase(stager))
    }

    @Test fun directoryUnknownOversizeAndNoncanonicalSourceRejected() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val importer = DavFileImporter({ _,_ -> error("Must not open") },stager)
        for (row in listOf(entry.copy(collection=true),entry.copy(bytes=null),entry.copy(bytes=-1),
            entry.copy(bytes=DavFileImporter.MAX_BYTES+1),entry.copy(name=".."),
            entry.copy(resource=URI("https://other.example/root/file")))) {
            reject { importer.stage(endpoint,parent,DavListing(listOf(row),0),row,id) }
        }
        assertNull(phase(stager))
    }

    @Test fun mismatchedResponseNeverOpensBodyAndCloses() {
        for (reply in listOf(Reply(URI("https://other.example/root/file")),Reply(target,status=206),
            Reply(target,status=302),Reply(target,status=401),Reply(target,contentLength=4),
            Reply(target,contentLength=-1),Reply(target,contentEncoding="gzip"),
            Reply(target,contentRange="bytes 0-2/3"))) {
            val stager = PrivateCopyStager(temp.newFolder().toPath())
            reject { DavFileImporter({_,_ -> reply},stager).stage(endpoint,parent,snapshot,entry,id) }
            assertEquals(CopyPhase.FAILED,phase(stager))
            assertEquals(0,reply.opens)
            assertEquals(1,reply.closes)
        }
    }

    @Test fun shortAndOverlongBodiesFailWithoutPublication() {
        for (bytes in listOf(byteArrayOf(1,2),byteArrayOf(1,2,3,4))) {
            val root = temp.newFolder().toPath()
            val stager = PrivateCopyStager(root)
            val reply = Reply(target,contentLength=null,bytes=bytes)
            reject { DavFileImporter({_,_ -> reply},stager).stage(endpoint,parent,snapshot,entry,id) }
            assertEquals(CopyPhase.FAILED,phase(stager))
            assertTrue(Files.size(root.resolve("$id.stage")) <= 3)
            assertFalse(Files.exists(root.resolve("$id.published")))
            assertTrue(reply.bodyClosed)
            assertEquals(1,reply.closes)
        }
    }

    @Test fun partialListingNeverOpensTransportAndUnknownResponseLengthStillWorksForCompleteListing() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        var calls = 0
        val importer = DavFileImporter({_,_ -> calls++; Reply(target,contentLength=null)},stager)
        reject { importer.stage(endpoint,parent,DavListing(listOf(entry),1),entry,id) }
        assertEquals(0,calls)
        assertNull(phase(stager))
        val receipt = importer.stage(endpoint,parent,snapshot,entry,id)
        assertEquals(1,calls)
        assertEquals(3L,receipt.evidence.bytes)
        assertEquals(CopyPhase.VERIFIED,phase(stager))
    }

    @Test fun closeFailurePreventsVerificationAndRedactsError() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val reply = Reply(target).also { it.closeFailure=true }
        try {
            DavFileImporter({_,_ -> reply},stager).stage(endpoint,parent,snapshot,entry,id)
            fail("Expected IOException")
        } catch (e: IOException) { assertEquals("WebDAV file import rejected",e.message); assertNull(e.cause) }
        assertEquals(CopyPhase.FAILED,phase(stager))
        assertEquals(1,reply.closes)
    }

    @Test fun cancellationBeforeAndDuringReadDoesNotVerify() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        reject { DavFileImporter({_,_ -> error("Must not open")},stager)
            .stage(endpoint,parent,snapshot,entry,id,cancelled={true}) }
        assertNull(phase(stager))
        var cancelled = false
        val reply = Reply(target)
        reply.stream = object : ByteArrayInputStream("abc".toByteArray()) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = super.read(b,off,len)
                cancelled=true
                return n
            }
        }
        reject { DavFileImporter({_,_ -> reply},stager)
            .stage(endpoint,parent,snapshot,entry,id,cancelled={cancelled}) }
        assertEquals(CopyPhase.CANCELLED,phase(stager))
        assertEquals(1,reply.closes)
    }

    @Test fun authenticatedReadAndNoReplay() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val c = credential()
        val importer = DavFileImporter({req,_ ->
            assertEquals("Basic dXNlcjpwYXNz",req.takeBasicAuthorization())
            Reply(target)
        },stager)
        assertEquals(3L,importer.stageAuthenticated(endpoint,parent,snapshot,entry,id,c).evidence.bytes)
        reject { importer.stageAuthenticated(endpoint,parent,snapshot,entry,UUID.randomUUID(),c) }
        assertFalse(c.tryClaim())
    }

    @Test fun collectionCredentialAndIgnoredCredentialCannotAuthorizeFile() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val c = requireNotNull(DavBasicCredential.create(endpoint,parent,"u".toCharArray(),"p".toCharArray()))
        reject { DavFileImporter({_,_ -> error("Must not open")},stager)
            .stageAuthenticated(endpoint,parent,snapshot,entry,id,c) }
        assertNull(phase(stager))
        val reply = Reply(target)
        val d = credential()
        reject { DavFileImporter({_,_ -> reply},stager).stageAuthenticated(endpoint,parent,snapshot,entry,id,d) }
        assertEquals(CopyPhase.FAILED,phase(stager))
        assertEquals(0,reply.opens)
        assertEquals(1,reply.closes)
        assertFalse(d.tryClaim())
    }

    @Test fun quotaAndDuplicateOperationNeverOpenSecondConnection() {
        val root = temp.newFolder().toPath()
        val small = PrivateCopyStager(root,workspaceBytes=1)
        reject { DavFileImporter({_,_ -> error("Must not open")},small).stage(endpoint,parent,snapshot,entry,id) }
        assertNull(phase(small))
        val stager = PrivateCopyStager(root)
        var calls = 0
        val importer = DavFileImporter({_,_ -> calls++; Reply(target)},stager)
        importer.stage(endpoint,parent,snapshot,entry,id)
        reject { importer.stage(endpoint,parent,snapshot,entry,id) }
        assertEquals(1,calls)
        assertEquals(CopyPhase.VERIFIED,phase(stager))
    }

    @Test fun cancellationDuringClosePreventsVerified() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        var cancelled = false
        val reply = Reply(target)
        reply.onClose = { cancelled = true }
        reject { DavFileImporter({_,_ -> reply},stager).stage(endpoint,parent,snapshot,entry,id,cancelled={cancelled}) }
        assertEquals(CopyPhase.CANCELLED,phase(stager))
        assertTrue(reply.bodyClosed)
        assertEquals(1,reply.closes)
    }

    @Test fun cancellationWithCloseFailureDoesNotLeakTransportDetails() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        var cancelled = false
        val reply = Reply(target).also { it.closeFailure = true }
        reply.stream = object : ByteArrayInputStream("abc".toByteArray()) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = super.read(b,off,len)
                cancelled = true
                return n
            }
        }
        try {
            DavFileImporter({_,_ -> reply},stager).stage(endpoint,parent,snapshot,entry,id,cancelled={cancelled})
            fail("Expected cancellation")
        } catch (e: StagedCopy.Cancelled) {
            assertTrue(e.suppressed.isEmpty())
            assertNull(e.cause)
        }
        assertEquals(CopyPhase.CANCELLED,phase(stager))
        assertEquals(1,reply.closes)
    }

    @Test fun zeroByteObservedFileIsValid() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val zero = entry.copy(bytes=0)
        val reply = Reply(target,contentLength=0,bytes=byteArrayOf())
        val receipt = DavFileImporter({_,_ -> reply},stager)
            .stage(endpoint,parent,DavListing(listOf(zero),0),zero,id)
        assertEquals(0L,receipt.evidence.bytes)
        assertEquals(CopyPhase.VERIFIED,phase(stager))
    }
    @Test fun exactVersionRequiredBeforeTransportAndBeforeBody() {
        var calls = 0
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val importer = DavFileImporter({ req,_ ->
            calls++
            assertEquals("\"v1\"",req.ifMatch)
            Reply(target,entityTag="\"v2\"")
        },stager)
        for (tag in listOf(null,"W/\"v1\"","*","\"bad\r\nheader\"")) {
            val unqualified = entry.copy(strongTag=tag)
            reject { importer.stage(endpoint,parent,DavListing(listOf(unqualified),0),unqualified,id) }
        }
        assertEquals(0,calls)
        assertNull(phase(stager))
        for (tag in listOf(null,"W/\"v1\"","\"v2\"")) {
            val reply = Reply(target,entityTag=tag)
            val next = UUID.randomUUID()
            reject { DavFileImporter({req,_ ->
                assertEquals("\"v1\"",req.ifMatch)
                reply
            },stager).stage(endpoint,parent,snapshot,entry,next) }
            assertEquals(0,reply.opens)
            assertEquals(1,reply.closes)
            assertEquals(CopyPhase.FAILED,stager.checkpoint(next)?.progress?.phase)
        }
        assertEquals(0,calls)
    }

}
