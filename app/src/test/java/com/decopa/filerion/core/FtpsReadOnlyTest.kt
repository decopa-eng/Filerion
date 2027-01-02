package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.UUID

class FtpsReadOnlyTest {
    @get:Rule val temp=TemporaryFolder()
    private val spec=requireNotNull(FtpsConnectionSpec.create("ftps://fixture","reader","/files"))
    private val facts="type=file;size=3;modify=20261227123456.123;unique=one; "
    private inner class Fixture : FtpsReadTransport {
        var failTerminal=false
        var changed=false
        var alias=false
        var flood=false
        var reads=0
        var completed=0
        var opened=0
        var closed=0
        override fun open(spec: FtpsConnectionSpec,cancelled: ()->Boolean): FtpsReadChannel {
            assertSame(this@FtpsReadOnlyTest.spec,spec)
            opened++
            return object : FtpsReadChannel {
                private var read=false
                private var terminal=false
                override fun mlst(path: String): String {
                    if (read) assertTrue(terminal)
                    return when(path) {
                        "/","/files" -> "type=dir; "+path
                        "/files/payload.txt" ->
                            (if (read && changed) facts.replace("unique=one","unique=two") else facts)+
                                if (alias) "/outside/payload.txt" else path
                        else -> throw IOException("Unexpected path")
                    }
                }
                override fun mlsd(path: String,visit: (String)->Unit) {
                    assertEquals("/files",path)
                    if (flood) repeat(FtpsReadOnly.MAX_ENTRIES+1) { visit("type=cdir; .") }
                    else {
                        visit("type=cdir; .")
                        visit("type=OS.unix=slink; link")
                        visit(facts+"payload.txt")
                    }
                }
                override fun openRead(path: String): ByteArrayInputStream {
                    assertEquals("/files/payload.txt",path)
                    reads++; read=true
                    return ByteArrayInputStream("abc".toByteArray())
                }
                override fun completeRead() {
                    assertTrue(read)
                    completed++
                    if (failTerminal) throw IOException("Negative final reply")
                    terminal=true
                }
                override fun close() { closed++ }
            }
        }
    }
    private fun denied(action: ()->Unit) {
        try { action(); fail("Unexpected success") } catch (_: IOException) {}
    }

    @Test fun machineFactsPreservePrecisionAndRejectAmbiguousOrMalformedFacts() {
        val row=requireNotNull(FtpsMachineFacts.parse(facts+"Türkçe file.txt"))
        assertEquals("Türkçe file.txt",row.name)
        assertEquals(3L,row.attributes.bytes)
        assertEquals("20261227123456.123",row.attributes.modified)
        assertEquals("one",row.attributes.unique)
        assertEquals(FtpsMachineFacts.Kind.OTHER,
            FtpsMachineFacts.parse("type=OS.unix=slink; link")?.attributes?.kind)
        for (bad in listOf("type=file;TYPE=dir; x","type=file;size=-1; x",
            "type=file;size=9223372036854775808; x","type=file;modify=20260230100000; x",
            "type=file;modify=20261227123456.1234567890; x","type=file; x\r\n",
            "type=file x","size=3; x","type=file; ","type=file; "+"a".repeat(16384)))
            assertNull(bad.take(100),FtpsMachineFacts.parse(bad))
    }

    @Test fun browserInvalidatesOldRowsAndCancellationWinsAfterPrivateVerification() {
        val fixture=Fixture()
        val stager=PrivateCopyStager(temp.newFolder().toPath())
        val browser=FtpsBrowserSession(FtpsReadOnly(spec,fixture,stager))
        val first=requireNotNull(browser.refresh())
        assertNull(browser.refresh())
        assertNull(browser.finish(first))
        assertTrue(first.run())
        assertFalse(first.run())
        assertEquals(FtpsBrowserSession.Status.LISTED,browser.finish(first)?.status)
        val old=requireNotNull(browser.current)
        val refresh=requireNotNull(browser.refresh())
        assertNull(browser.stage(old,old.entries.single()))
        assertTrue(refresh.run())
        assertEquals(FtpsBrowserSession.Status.LISTED,browser.finish(refresh)?.status)
        val current=requireNotNull(browser.current)
        assertNull(browser.stage(old,old.entries.single()))
        assertNull(browser.enter(current,current.entries.single()))
        val read=requireNotNull(browser.stage(current,current.entries.single()))
        assertNull(browser.current)
        assertNull(browser.refresh())
        assertTrue(read.run())
        assertTrue(browser.cancel())
        val cancelled=requireNotNull(browser.finish(read))
        assertEquals(FtpsBrowserSession.Status.CANCELLED,cancelled.status)
        assertNull(cancelled.receipt)
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(requireNotNull(cancelled.operationId))?.progress?.phase)
        assertNull(browser.finish(read))
        val rejected=requireNotNull(browser.refresh())
        assertEquals(FtpsBrowserSession.Status.CANCELLED,browser.abandon(rejected)?.status)
        assertFalse(rejected.run())
        val closing=requireNotNull(browser.refresh())
        val opened=fixture.opened
        browser.close()
        assertTrue(closing.run())
        assertEquals(opened,fixture.opened)
        assertNull(browser.finish(closing))
        assertNull(browser.refresh())
    }

    @Test fun onlyExactListedFileWithPositiveTerminalReplyAndUnchangedFactsCanVerify() {
        val fixture=Fixture()
        val stager=PrivateCopyStager(temp.newFolder().toPath())
        val client=FtpsReadOnly(spec,fixture,stager)
        val listing=client.list(emptyList())
        val entry=listing.entries.single()
        assertEquals("payload.txt",entry.name)
        assertEquals(1,listing.skipped)
        denied { client.stage(listing,FtpsReadOnly.Entry(entry.name,entry.attributes),UUID.randomUUID()) }
        fixture.alias=true
        denied { client.stage(listing,entry,UUID.randomUUID()) }
        assertEquals(0,fixture.reads)
        fixture.alias=false
        val receipt=client.stage(listing,entry,UUID.randomUUID())
        assertEquals(receipt,stager.revalidate(receipt.operationId))
        fixture.failTerminal=true
        val failed=UUID.randomUUID()
        denied { client.stage(listing,entry,failed) }
        assertEquals(CopyPhase.FAILED,stager.checkpoint(failed)?.progress?.phase)
        fixture.failTerminal=false
        fixture.changed=true
        val changed=UUID.randomUUID()
        denied { client.stage(listing,entry,changed) }
        assertEquals(CopyPhase.FAILED,stager.checkpoint(changed)?.progress?.phase)
        fixture.flood=true
        denied { client.list(emptyList()) }
        assertEquals(3,fixture.completed)
        assertEquals(fixture.opened,fixture.closed)
    }
    @Test fun revokedAuthorityIsStickyAndSuppressesLateVerifiedReceipt() {
        val fixture = Fixture()
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val client = FtpsReadOnly(spec,fixture,stager)
        var granted = true
        val queued = FtpsBrowserSession(client) { granted }
        val waiting = requireNotNull(queued.refresh())
        granted = false
        assertTrue(waiting.run())
        granted = true
        assertEquals(FtpsBrowserSession.Status.CANCELLED,queued.finish(waiting)?.status)
        assertEquals(0,fixture.opened)
        assertNull(queued.refresh())
        val browser = FtpsBrowserSession(client) { granted }
        val first = requireNotNull(browser.refresh())
        assertTrue(first.run())
        assertEquals(FtpsBrowserSession.Status.LISTED,browser.finish(first)?.status)
        val listing = requireNotNull(browser.current)
        val entry = listing.entries.single()
        val stage = requireNotNull(browser.stage(listing,entry))
        assertTrue(stage.run())
        granted = false
        val completion = requireNotNull(browser.finish(stage))
        assertEquals(FtpsBrowserSession.Status.CANCELLED,completion.status)
        assertNull(completion.receipt)
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(requireNotNull(stage.operationId))?.progress?.phase)
        granted = true
        assertNull(browser.current)
        assertNull(browser.refresh())
        assertFalse(browser.canStage(listing,entry))
        val denied = FtpsBrowserSession(client) { throw SecurityException("Fixture authority unavailable") }
        assertNull(denied.refresh())
        assertNull(denied.current)
        val fresh = FtpsBrowserSession(client) { granted }
        assertNotNull(fresh.refresh())
    }

}
