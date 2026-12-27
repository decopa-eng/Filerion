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
}
