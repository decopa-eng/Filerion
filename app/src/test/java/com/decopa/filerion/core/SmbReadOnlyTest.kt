package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID

class SmbReadOnlyTest {
    @get:Rule val temp=TemporaryFolder()
    private val spec=requireNotNull(SmbConnectionSpec.create("smb://fixture","Documents","","reader","/files"))
    private val directory=SmbAttributes(SmbNodeKind.DIRECTORY,false,null,null,null,null)
    private val file=SmbAttributes(SmbNodeKind.FILE,false,3,"0000000000000001",10,11)
    private val security=SmbSessionSecurity(0x0311,true,false,false,true,true,true,true)
    private inner class Fixture: SmbReadTransport {
        var observedSecurity=security
        var reparse=false
        var changedHandle=false
        var failHandleClose=false
        var flood=false
        var lists=0
        var streams=0
        var handles=0
        var handleCloses=0
        var opens=0
        var closes=0
        override fun open(spec: SmbConnectionSpec,cancelled: ()->Boolean): SmbReadChannel {
            assertSame(this@SmbReadOnlyTest.spec,spec)
            opens++
            return object: SmbReadChannel {
                override fun security()=observedSecurity
                override fun observe(path: String)=when(path) {
                    "" -> directory
                    "files" -> directory.copy(reparsePoint=reparse)
                    "files\\payload.txt" -> file
                    else -> throw IOException("Unexpected path")
                }
                override fun list(path: String,visit: (String,SmbAttributes)->Unit) {
                    assertEquals("files",path); lists++
                    if(flood) repeat(SmbReadOnly.MAX_ENTRIES+1) { visit(".",directory) }
                    else {
                        visit(".",directory)
                        visit("payload.txt",file)
                        visit("link.txt",file.copy(reparsePoint=true))
                    }
                }
                override fun openRead(path: String): SmbReadHandle {
                    assertEquals("files\\payload.txt",path); handles++
                    return object: SmbReadHandle {
                        private var read=false
                        override fun attributes()=if(read && changedHandle) file.copy(changeTicks=12) else file
                        override fun openStream(): InputStream {
                            assertFalse(read); read=true; streams++
                            return ByteArrayInputStream("abc".toByteArray())
                        }
                        override fun close() {
                            handleCloses++
                            if(failHandleClose) throw IOException("Fixture handle close failure")
                        }
                    }
                }
                override fun close() { closes++ }
            }
        }
    }
    private fun denied(action: ()->Unit) {
        try { action(); fail("Unexpected SMB success") } catch(_: IOException) {}
    }
    @Test fun onlyAuthenticatedSignedBidirectionallyEncryptedSmb3CanList() {
        val fixture=Fixture()
        val client=SmbReadOnly(spec,fixture,PrivateCopyStager(temp.newFolder().toPath()))
        for(bad in listOf(security.copy(dialect=0x0210),security.copy(authenticated=false),
            security.copy(guest=true),security.copy(anonymous=true),security.copy(signingRequired=false),
            security.copy(encryptedRequests=false),security.copy(encryptedResponses=false),
            security.copy(referralsDisabled=false))) {
            fixture.observedSecurity=bad
            denied { client.list(emptyList()) }
        }
        assertEquals(0,fixture.lists)
        fixture.observedSecurity=security
        fixture.reparse=true
        denied { client.list(emptyList()) }
        assertEquals(0,fixture.lists)
        fixture.reparse=false
        assertEquals(listOf("payload.txt"),client.list(emptyList()).entries.map { it.name })
        fixture.flood=true
        denied { client.list(emptyList()) }
        assertEquals(fixture.opens,fixture.closes)
    }
    @Test fun exactListedFileRequiresUnchangedOwnedHandleAndSuccessfulClose() {
        val fixture=Fixture()
        val stager=PrivateCopyStager(temp.newFolder().toPath())
        val client=SmbReadOnly(spec,fixture,stager)
        val listing=client.list(emptyList())
        val entry=listing.entries.single()
        assertEquals(1,listing.skipped)
        denied { client.stage(listing,SmbReadOnly.Entry(entry.name,entry.attributes),UUID.randomUUID()) }
        denied { SmbReadOnly(spec,fixture,stager).stage(listing,entry,UUID.randomUUID()) }
        assertEquals(0,fixture.handles)
        val receipt=client.stage(listing,entry,UUID.randomUUID())
        assertEquals(3L,receipt.evidence.bytes)
        assertEquals(receipt,stager.revalidate(receipt.operationId))
        fixture.changedHandle=true
        val changed=UUID.randomUUID()
        denied { client.stage(listing,entry,changed) }
        assertEquals(CopyPhase.FAILED,stager.checkpoint(changed)?.progress?.phase)
        fixture.changedHandle=false
        fixture.failHandleClose=true
        val failed=UUID.randomUUID()
        denied { client.stage(listing,entry,failed) }
        assertEquals(CopyPhase.FAILED,stager.checkpoint(failed)?.progress?.phase)
        assertEquals(3,fixture.streams)
        assertEquals(fixture.handles,fixture.handleCloses)
        assertEquals(fixture.opens,fixture.closes)
    }
}
