package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

class SftpReadOnlyTest {
    @get:Rule val temp = TemporaryFolder()
    private val content = "abc".toByteArray()
    private val file = SftpAttributes(SftpNodeKind.FILE,3,10)
    private val directory = SftpAttributes(SftpNodeKind.DIRECTORY,null,10)
    private val link = SftpAttributes(SftpNodeKind.LINK,null,10)
    private val spec = requireNotNull(SftpConnectionSpec.create("sftp://fixture","reader","/files",
        "SHA256:"+Base64.getEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(ByteArray(32)))))

    private inner class Fixture : SftpReadTransport {
        var linkedRoot = false
        var alias = false
        var changedAfterRead = false
        var failClose = false
        var flood = false
        var opens = 0
        var closes = 0
        var reads = 0
        override fun open(spec: SftpConnectionSpec, cancelled: () -> Boolean): SftpReadChannel {
            assertSame(this@SftpReadOnlyTest.spec,spec)
            opens++
            return object : SftpReadChannel {
                private var read = false
                override fun lstat(path: String): SftpAttributes = when(path) {
                    "/" -> directory
                    "/files" -> if (linkedRoot) link else directory
                    "/files/payload.txt" -> if (read && changedAfterRead) file.copy(modifiedSeconds=11) else file
                    else -> throw IOException("Unexpected path")
                }
                override fun realpath(path: String) = if (alias) "/outside" else path
                override fun list(path: String, visit: (String,SftpAttributes) -> Unit) {
                    assertEquals("/files",path)
                    if (flood) repeat(SftpReadOnly.MAX_ENTRIES+1) { visit(".",directory) }
                    else {
                        visit(".",directory); visit("..",directory)
                        visit("payload.txt",file); visit("link.txt",link)
                    }
                }
                override fun openRead(path: String): InputStream {
                    assertEquals("/files/payload.txt",path)
                    reads++; read=true
                    return ByteArrayInputStream(content)
                }
                override fun close() {
                    closes++
                    if (failClose) throw IOException("Fixture close failed")
                }
            }
        }
    }

    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected SFTP success") } catch (_: IOException) {}
    }

    @Test fun boundedListingAndExactSelectionImportOnlyRegularFile() {
        val fixture = Fixture()
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val client = SftpReadOnly(spec,fixture,stager)
        val listing = client.list(emptyList())
        assertEquals(listOf("payload.txt"),listing.entries.map { it.name })
        assertEquals(1,listing.skipped)
        val entry = listing.entries.single()
        denied { client.stage(listing,SftpReadOnly.Entry(entry.name,entry.attributes),UUID.randomUUID()) }
        denied { SftpReadOnly(spec,fixture,stager).stage(listing,entry,UUID.randomUUID()) }
        assertEquals(0,fixture.reads)
        val receipt = client.stage(listing,entry,UUID.randomUUID())
        assertEquals(3L,receipt.evidence.bytes)
        assertEquals(receipt,stager.revalidate(receipt.operationId))
        assertEquals(2,fixture.opens)
        assertEquals(fixture.opens,fixture.closes)
        assertEquals(1,fixture.reads)
        fixture.flood=true
        denied { client.list(emptyList()) }
        assertEquals(fixture.opens,fixture.closes)
    }

    @Test fun browserConsumesSelectionsAndLateCancellationSuppressesReceipt() {
        val fixture = Fixture()
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val browser = SftpBrowserSession(SftpReadOnly(spec,fixture,stager))
        val first = requireNotNull(browser.refresh())
        assertNull(browser.refresh())
        assertNull(browser.finish(first))
        assertTrue(first.run())
        assertFalse(first.run())
        assertEquals(SftpBrowserSession.Status.LISTED,browser.finish(first)?.status)
        val old = requireNotNull(browser.current)
        val refresh = requireNotNull(browser.refresh())
        assertNull(browser.stage(old,old.entries.single()))
        assertTrue(refresh.run())
        assertEquals(SftpBrowserSession.Status.LISTED,browser.finish(refresh)?.status)
        val current = requireNotNull(browser.current)
        assertNull(browser.stage(old,old.entries.single()))
        val stage = requireNotNull(browser.stage(current,current.entries.single()))
        assertNull(browser.current)
        assertNull(browser.refresh())
        assertTrue(stage.run())
        assertTrue(browser.cancel())
        val stopped = requireNotNull(browser.finish(stage))
        assertEquals(SftpBrowserSession.Status.CANCELLED,stopped.status)
        assertNull(stopped.receipt)
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(requireNotNull(stopped.operationId))?.progress?.phase)
        assertNull(browser.finish(stage))
        val abandoned = requireNotNull(browser.refresh())
        assertEquals(SftpBrowserSession.Status.CANCELLED,browser.abandon(abandoned)?.status)
        assertFalse(abandoned.run())
        val closing = requireNotNull(browser.refresh())
        val opens = fixture.opens
        browser.close()
        assertTrue(closing.run())
        assertEquals(opens,fixture.opens)
        assertNull(browser.finish(closing))
        assertNull(browser.refresh())
    }

    @Test fun linksAliasesChangedFilesAndCloseFailureCannotVerifyPrivateCopy() {
        val fixture = Fixture()
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val client = SftpReadOnly(spec,fixture,stager)
        val listing = client.list(emptyList())
        val entry = listing.entries.single()
        fixture.linkedRoot=true
        denied { client.list(emptyList()) }
        denied { client.stage(listing,entry,UUID.randomUUID()) }
        fixture.linkedRoot=false
        fixture.alias=true
        denied { client.stage(listing,entry,UUID.randomUUID()) }
        assertEquals(0,fixture.reads)
        fixture.alias=false
        fixture.changedAfterRead=true
        val changed = UUID.randomUUID()
        denied { client.stage(listing,entry,changed) }
        assertEquals(CopyPhase.FAILED,stager.checkpoint(changed)?.progress?.phase)
        fixture.changedAfterRead=false
        fixture.failClose=true
        val closeFailed = UUID.randomUUID()
        denied { client.stage(listing,entry,closeFailed) }
        assertEquals(CopyPhase.FAILED,stager.checkpoint(closeFailed)?.progress?.phase)
        assertEquals(2,fixture.reads)
        assertEquals(fixture.opens,fixture.closes)
    }
    @Test fun revokedAuthorityIsStickyAndSuppressesLateVerifiedReceipt() {
        val fixture = Fixture()
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val client = SftpReadOnly(spec,fixture,stager)
        var granted = true
        val queued = SftpBrowserSession(client) { granted }
        val waiting = requireNotNull(queued.refresh())
        granted = false
        assertTrue(waiting.run())
        granted = true
        assertEquals(SftpBrowserSession.Status.CANCELLED,queued.finish(waiting)?.status)
        assertEquals(0,fixture.opens)
        assertNull(queued.refresh())
        val browser = SftpBrowserSession(client) { granted }
        val first = requireNotNull(browser.refresh())
        assertTrue(first.run())
        assertEquals(SftpBrowserSession.Status.LISTED,browser.finish(first)?.status)
        val listing = requireNotNull(browser.current)
        val entry = listing.entries.single()
        val stage = requireNotNull(browser.stage(listing,entry))
        assertTrue(stage.run())
        granted = false
        val completion = requireNotNull(browser.finish(stage))
        assertEquals(SftpBrowserSession.Status.CANCELLED,completion.status)
        assertNull(completion.receipt)
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(requireNotNull(stage.operationId))?.progress?.phase)
        granted = true
        assertNull(browser.current)
        assertNull(browser.refresh())
        assertFalse(browser.canStage(listing,entry))
        val denied = SftpBrowserSession(client) { throw SecurityException("Fixture authority unavailable") }
        assertNull(denied.refresh())
        assertNull(denied.current)
        val fresh = SftpBrowserSession(client) { granted }
        assertNotNull(fresh.refresh())
    }

    @Test fun clientKeyChangeRetiresSelectionEvenForSameUsername() {
        val fixture = Fixture()
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val binding = SftpClientKeyBinding()
        val first = ByteArray(32) { 1 }
        val other = ByteArray(32) { 2 }
        val client = SftpReadOnly(spec,fixture,stager)
        val browser = SftpBrowserSession(client,binding::current)
        assertTrue(binding.bind(first))
        assertTrue(binding.bind(first.copyOf()))
        val load = requireNotNull(browser.refresh())
        assertTrue(load.run())
        assertEquals(SftpBrowserSession.Status.LISTED,browser.finish(load)?.status)
        val listing = requireNotNull(browser.current)
        val entry = listing.entries.single()
        val work = requireNotNull(browser.stage(listing,entry))
        assertFalse(binding.bind(other))
        assertFalse(binding.bind(first))
        assertTrue(work.run())
        assertEquals(SftpBrowserSession.Status.CANCELLED,browser.finish(work)?.status)
        assertEquals(1,fixture.opens)
        assertEquals(0,fixture.reads)
        assertNull(stager.checkpoint(requireNotNull(work.operationId)))
        assertNull(browser.refresh())
        assertNull(browser.current)
        assertFalse(browser.canStage(listing,entry))
        assertArrayEquals(ByteArray(32) { 1 },first)
        assertEquals("SftpClientKeyBinding(redacted)",binding.toString())
        val fresh = SftpClientKeyBinding()
        assertTrue(fresh.bind(other))
        fresh.close()
        assertFalse(fresh.bind(other))
        val invalid = SftpClientKeyBinding()
        assertFalse(invalid.bind(null))
        assertFalse(invalid.bind(first))
    }

}
