package com.decopa.filerion.core

import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DraftExportTest {
    @get:Rule val temp = TemporaryFolder()
    private val entry = DirectoryEntry("opaque","source.json","application/json",null,null)
    private val listing = DirectoryResult.Entries(listOf(entry),true)
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }
    @Test fun exactBytesWithBomAndMixedLineEndings() {
        val text = "a\r\nb\rc\n🙂"
        val payload = DraftExport.prepare(entry,listing,TextDraft("old",true),text,"edited.json")
        assertArrayEquals(("\uFEFF"+text).toByteArray(),payload.open().use { it.readBytes() })
        assertEquals(("\uFEFF"+text).toByteArray().size.toLong(),payload.bytes)
        assertEquals("opaque",payload.sourceId)
        assertEquals("application/json",payload.mime)
        assertEquals("edited.json",payload.name)
    }
    @Test fun repeatedReadsAreIndependentAndEmptySupported() {
        val p = DraftExport.prepare(entry,listing,TextDraft("old",false),"","edited.json")
        assertEquals(0L,p.bytes)
        repeat(2) { assertEquals(-1,p.open().use { it.read() }) }
    }
    @Test fun sourceNameAliasesRejected() {
        for (bad in listOf("source.json","SOURCE.JSON","ＳＯＵＲＣＥ.json","../x","CON","")) {
            reject { DraftExport.prepare(entry,listing,TextDraft("a",false),"a",bad) }
        }
    }
    @Test fun suggestedNameAlwaysPortableAndDistinct() {
        for (name in listOf("source.json","../x","CON","x".repeat(4096),"edited-copy")) {
            assertTrue(DraftExport.validName(DraftExport.suggestedName(name),name))
        }
    }
    @Test fun sourceMustBeExactObservedSupportedType() {
        reject { DraftExport.prepare(entry.copy(),listing,TextDraft("a",false),"a","other.json") }
        val others = List(DirectoryListing.MAX_ENTRIES-1) { entry.copy(documentId="other"+it) }
        val partial = DirectoryResult.Entries(others+entry,false)
        assertTrue(TextDraftPolicy.eligible(entry,partial))
        assertEquals(entry.documentId,DraftExport.prepare(entry,partial,TextDraft("a",false),"a","other.json").sourceId)
        for (rows in listOf(listOf(entry,entry),listOf(entry.copy(),entry),
            listOf(entry,entry.copy(displayName="alias")),others+entry+entry.copy(documentId="extra"))) {
            val ambiguous = DirectoryResult.Entries(rows,false)
            assertFalse(TextDraftPolicy.eligible(entry,ambiguous))
            reject { DraftExport.prepare(entry,ambiguous,TextDraft("a",false),"a","other.json") }
        }
        val bad = entry.copy(mimeType="application/octet-stream")
        reject { DraftExport.prepare(bad,DirectoryResult.Entries(listOf(bad),true),TextDraft("a",false),"a","other") }
    }
    @Test fun invalidDraftCannotCreateExportPayload() {
        for (bad in listOf("\ud800","\u202e","a".repeat(16385))) {
            reject { DraftExport.prepare(entry,listing,TextDraft("a",false),bad,"other.json") }
        }
    }
    @Test fun verifiedPrivateStagingUsesEditedBytesNotOriginal() {
        val p = DraftExport.prepare(entry,listing,TextDraft("old",true),"new\r\n","other.json")
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(UUID.randomUUID(),p::open,TextDraftPolicy.MAX_BYTES.toLong(),p.bytes)
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(receipt.operationId)?.progress?.phase)
        assertArrayEquals("\uFEFFnew\r\n".toByteArray(),Files.readAllBytes(root.resolve(receipt.operationId.toString()+".stage")))
    }
    @Test fun stageCancellationDoesNotPublish() {
        val p = DraftExport.prepare(entry,listing,TextDraft("old",false),"new","other.json")
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val id = UUID.randomUUID()
        reject { stager.stage(id,p::open,TextDraftPolicy.MAX_BYTES.toLong(),p.bytes) { true } }
        assertFalse(stager.checkpoint(id)?.progress?.phase == CopyPhase.COMMITTED)
    }
}
