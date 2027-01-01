package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ZipPreviewWorkspaceTest {
    @get:Rule val temp = TemporaryFolder()
    private fun archive(): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use {
            it.putNextEntry(ZipEntry("file.txt"))
            it.write(byteArrayOf(1,2,3))
            it.closeEntry()
        }
        return bytes.toByteArray()
    }
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }
    private fun empty(root: Path) = Files.newDirectoryStream(root).use { !it.iterator().hasNext() }

    @Test fun repeatedSuccessDoesNotLeavePayloadOrJournal() {
        val root = temp.newFolder().toPath()
        val workspace = ZipPreviewWorkspace(root)
        val bytes = archive()
        val expectedDigest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        for (length in listOf(null,bytes.size.toLong())) {
            var opens = 0
            val observed = workspace.readObservation({ opens++; ByteArrayInputStream(bytes) },length)
            assertEquals("file.txt",observed.value.single().name)
            assertEquals(StagedCopyEvidence(bytes.size.toLong(),expectedDigest),observed.evidence)
            assertEquals(1,opens)
            assertTrue(empty(root))
        }
        assertEquals("file.txt",workspace.read({ ByteArrayInputStream(bytes) },bytes.size.toLong()).single().name)
        assertTrue(empty(root))
    }

    @Test fun archiveFilteringUsesOnlyDisplayedLabelsAndRejectsInvalidQueries() {
        val prefix = "a".repeat(239)
        val members = listOf(
            ZipMember("folder/Report.TXT",false,1,1,0,0),
            ZipMember("folder/",true,0,0,0,0),
            ZipMember(prefix+"😀hidden",false,1,1,0,0),
            ZipMember("Türkçe.txt",false,1,1,0,0)
        )
        val labels = members.map(ZipMemberView::label)
        assertEquals(prefix+"…",labels[2])
        assertEquals(listOf(0,1,2,3),ZipMemberView.matchingIndices(labels,""))
        assertEquals(listOf(0,1),ZipMemberView.matchingIndices(labels,"FOLDER/"))
        assertEquals(listOf(0,3),ZipMemberView.matchingIndices(labels,".txt"))
        assertEquals(emptyList<Int>(),ZipMemberView.matchingIndices(labels,"hidden"))
        assertEquals(emptyList<Int>(),ZipMemberView.matchingIndices(labels,".*"))
        for (bad in listOf("x".repeat(257),"\n","\uD800","\uDC00"))
            assertNull(ZipMemberView.matchingIndices(labels,bad))
        assertEquals(512,ZipMemberView.matchingIndices(List(512) { "file" },"file")!!.size)
        assertNull(ZipMemberView.matchingIndices(List(513) { "file" },"file"))
    }

    @Test fun malformedArchiveAndSizeMismatchAreCleaned() {
        val root = temp.newFolder().toPath()
        val workspace = ZipPreviewWorkspace(root)
        reject { workspace.read({ ByteArrayInputStream(ByteArray(22)) },22) }
        assertTrue(empty(root))
        val bytes = archive()
        reject { workspace.read({ ByteArrayInputStream(bytes) },bytes.size.toLong()+1) }
        assertTrue(empty(root))
    }

    @Test fun cancelledCopyCleansOnlyItsOwnSlot() {
        val root = temp.newFolder().toPath()
        val workspace = ZipPreviewWorkspace(root)
        var cancelled = false
        val bytes = archive()
        reject {
            workspace.read({ object : ByteArrayInputStream(bytes) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val n = super.read(b,off,len)
                    cancelled = true
                    return n
                }
            } },null) { cancelled }
        }
        assertTrue(empty(root))
    }

    @Test fun staleDisposableSlotCanBeReclaimedButUnknownFileCannot() {
        val root = temp.newFolder().toPath()
        val slot = root.resolve("preview.zip")
        Files.write(slot,byteArrayOf(9))
        val unknown = Files.write(root.resolve("unknown"),byteArrayOf(7))
        val workspace = ZipPreviewWorkspace(root)
        reject { workspace.read({ error("Must not open") },null) }
        assertArrayEquals(byteArrayOf(9),Files.readAllBytes(slot))
        assertArrayEquals(byteArrayOf(7),Files.readAllBytes(unknown))
        Files.delete(unknown)
        assertEquals(1,workspace.read({ ByteArrayInputStream(archive()) },null).size)
        assertTrue(empty(root))
    }

    @Test fun symlinkAndDirectoryInSlotNeverRemoved() {
        val root = temp.newFolder().toPath()
        val other = Files.write(temp.newFile().toPath(),byteArrayOf(7))
        val slot = root.resolve("preview.zip")
        Files.createSymbolicLink(slot,other)
        val workspace = ZipPreviewWorkspace(root)
        reject { workspace.read({ error("Must not open") },null) }
        assertTrue(Files.isSymbolicLink(slot))
        assertArrayEquals(byteArrayOf(7),Files.readAllBytes(other))
        Files.delete(slot)
        Files.createDirectory(slot)
        reject { workspace.read({ error("Must not open") },null) }
        assertTrue(Files.isDirectory(slot))
    }

    @Test fun rejectedSizeOrAlreadyCancelledNeverOpensSource() {
        val root = temp.newFolder().toPath()
        val workspace = ZipPreviewWorkspace(root)
        reject { workspace.read({ error("Must not open") },21) }
        reject { workspace.read({ error("Must not open") },ZipMetadataIndex.MAX_ARCHIVE+1) }
        reject { workspace.read({ error("Must not open") },null) { true } }
        assertTrue(empty(root))
    }

    @Test fun reentrantReadIsDeniedWithoutReplacingActiveSlot() {
        val root = temp.newFolder().toPath()
        val workspace = ZipPreviewWorkspace(root)
        val bytes = archive()
        assertEquals(1,workspace.read({
            reject { workspace.read({ error("Must not open") },null) }
            ByteArrayInputStream(bytes)
        },null).size)
        assertTrue(empty(root))
    }

    @Test fun literalMemberPreviewChecksFullLengthCrcScopeAndClearsPrivateSlot() {
        val root = temp.newFolder().toPath()
        val workspace = ZipPreviewWorkspace(root)
        fun textZip(payload: ByteArray): ByteArray = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zip ->
                zip.putNextEntry(ZipEntry("folder/report.txt"))
                zip.write(payload)
                zip.closeEntry()
            }
        }.toByteArray()
        val bytes = textZip("Türkçe\n<script>literal</script>".toByteArray())
        val observed = workspace.readObservation({ ByteArrayInputStream(bytes) },null)
        val member = observed.value.single()
        fun read(payload: ByteArray,approved: StagedCopyEvidence=observed.evidence,
                 selected: ZipMember=member,stopped: Boolean=false) =
            workspace.readMemberText({ ByteArrayInputStream(payload) },null,approved,selected,{stopped})
        assertEquals("Türkçe\n<script>literal</script>",read(bytes).text)
        assertTrue(empty(root))
        reject { read(textZip("changed".toByteArray())) }
        reject { read(bytes,selected=member.copy(name="different.txt")) }
        reject { read(bytes,stopped=true) }
        assertFalse(ZipMemberTextPolicy.eligible(member.copy(name="binary.exe")))
        assertFalse(ZipMemberTextPolicy.eligible(member.copy(bytes=PlainTextPreview.MAX_BYTES+1L)))
        val invalid = textZip(byteArrayOf(0,65))
        val invalidObserved = workspace.readObservation({ ByteArrayInputStream(invalid) },null)
        reject { read(invalid,invalidObserved.evidence,invalidObserved.value.single()) }
        val long = textZip("x".repeat(PlainTextPreview.MAX_CHARS+1).toByteArray())
        val longObserved = workspace.readObservation({ ByteArrayInputStream(long) },null)
        assertTrue(read(long,longObserved.evidence,longObserved.value.single()).truncated)
        assertTrue(empty(root))
    }

    @Test fun selectedMemberStagesVerifiedBytesAndRejectsChangedArchiveOrSelection() {
        val root = temp.newFolder().toPath()
        val workspace = ZipPreviewWorkspace(root)
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val bytes = archive()
        val observed = workspace.readObservation({ ByteArrayInputStream(bytes) },null)
        val member = observed.value.single()
        fun stage(approved: StagedCopyEvidence, selected: ZipMember): PrivateStageReceipt =
            stager.stageScoped(java.util.UUID.randomUUID(),ZipExtractionPolicy.MAX_MEMBER_BYTES,
                selected.bytes,{ false }) { consume ->
                workspace.extract({ ByteArrayInputStream(bytes) },null,approved,selected,{ false },consume)
            }
        val receipt = stage(observed.evidence,member)
        assertEquals(3L,receipt.evidence.bytes)
        assertEquals("039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81",
            receipt.evidence.sha256)
        assertTrue(empty(root))
        reject { stage(observed.evidence.copy(sha256="0".repeat(64)),member) }
        reject { stage(observed.evidence,member.copy(name="different.txt")) }
        reject { stage(observed.evidence,member.copy(bytes=ZipExtractionPolicy.MAX_MEMBER_BYTES+1)) }
        assertTrue(empty(root))
    }

    @Test fun memberCrcMismatchAndCancellationNeverCompleteExtraction() {
        val root = temp.newFolder().toPath()
        val workspace = ZipPreviewWorkspace(root)
        val bytes = archive()
        val observed = workspace.readObservation({ ByteArrayInputStream(bytes) },null)
        val member = observed.value.single()
        reject {
            workspace.extract({ ByteArrayInputStream(bytes) },null,observed.evidence,member,{ false }) { open,_ ->
                open().use { it.read() }
            }
        }
        assertTrue(empty(root))
        // All bytes and a matching CRC are insufficient without an EOF observation.
        reject {
            workspace.extract({ ByteArrayInputStream(bytes) },null,observed.evidence,member,{ false }) { open,_ ->
                open().use { assertArrayEquals(byteArrayOf(1,2,3),it.readNBytes(3)) }
            }
        }
        assertTrue(empty(root))
        workspace.extract({ ByteArrayInputStream(bytes) },null,observed.evidence,member,{ false }) { open,_ ->
            open().use {
                assertEquals(1,it.read())
                assertArrayEquals(byteArrayOf(2,3),it.readBytes())
            }
        }
        assertTrue(empty(root))
        var stopped = false
        reject {
            workspace.extract({ ByteArrayInputStream(bytes) },null,observed.evidence,member,{ stopped }) { open,_ ->
                open().use { it.readBytes() }
                stopped = true
            }
        }
        assertTrue(empty(root))
        assertEquals("file.txt",ZipExtractionPolicy.name(member.copy(name="folder/file.txt")))
        assertFalse(ZipExtractionPolicy.eligible(member.copy(name="folder/",directory=true)))
    }

    @Test fun policyRequiresExactObservedZipAndBoundedSize() {
        val entry = DirectoryEntry("id","file.zip","application/zip",22,null)
        val listing = DirectoryResult.Entries(listOf(entry),true)
        assertTrue(ZipPreviewPolicy.eligible(entry,listing))
        assertFalse(ZipPreviewPolicy.eligible(entry.copy(),listing))
        assertFalse(ZipPreviewPolicy.eligible(entry,listing.copy(entries=listOf(entry,entry))))
        assertFalse(ZipPreviewPolicy.eligible(entry,listing.copy(entries=listOf(entry.copy(displayName="alias"),entry))))
        val others = List(DirectoryListing.MAX_ENTRIES-1) { entry.copy(documentId="other-$it") }
        assertTrue(ZipPreviewPolicy.eligible(entry,listing.copy(entries=others+entry,complete=false)))
        assertFalse(ZipPreviewPolicy.eligible(entry,listing.copy(entries=others+entry+entry.copy(documentId="extra"),complete=false)))
        for (other in listOf(entry.copy(mimeType="application/octet-stream"),
            entry.copy(sizeBytes=21),entry.copy(sizeBytes=ZipMetadataIndex.MAX_ARCHIVE+1))) {
            assertFalse(ZipPreviewPolicy.eligible(other,DirectoryResult.Entries(listOf(other),true)))
        }
        val unknown = entry.copy(sizeBytes=null,mimeType="application/x-zip-compressed")
        assertTrue(ZipPreviewPolicy.eligible(unknown,DirectoryResult.Entries(listOf(unknown),false)))
    }
}
