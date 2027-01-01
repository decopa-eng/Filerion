package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import java.util.zip.ZipInputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ZipCreationTest {
    @get:Rule val temp = TemporaryFolder()
    private val a = DirectoryEntry("a","Türkçe.txt","text/plain",3,null)
    private val b = DirectoryEntry("b","empty.bin","application/octet-stream",0,null)
    private val listing = DirectoryResult.Entries(listOf(a,b),true)
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }

    @Test fun selectedFilesRoundTripAndBindAllSourceIdentities() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val sources = MergeSourceExclusion(listOf("a".repeat(64),"b".repeat(64)))
        val receipt = ZipCreation.create(listOf(a,b),listing,{ false },{ entry,consume ->
            consume({ ByteArrayInputStream(if (entry === a) byteArrayOf(1,2,3) else byteArrayOf()) },
                { false },entry.sizeBytes)
        }) { open,length ->
            ZipInputStream(open(),Charsets.UTF_8).use { zip ->
                assertEquals(a.displayName,zip.nextEntry.name)
                assertArrayEquals(byteArrayOf(1,2,3),zip.readBytes())
                assertEquals(b.displayName,zip.nextEntry.name)
                assertArrayEquals(byteArrayOf(),zip.readBytes())
                assertNull(zip.nextEntry)
            }
            stager.stageGeneratedArchive(UUID.randomUUID(),open,length,sources,{ false })
        }
        assertEquals(sources.commitment,stager.checkpoint(receipt.operationId)?.mergeSourcesSha256)
        assertEquals(receipt,stager.revalidate(receipt.operationId))
    }

    @Test fun invalidSelectionsAndChangedOrCancelledSourcesNeverPublish() {
        val collision = b.copy(displayName="TÜRKÇE.TXT")
        val oversized = b.copy(sizeBytes=ZipCreation.MAX_SOURCE_BYTES)
        for (bad in listOf(listOf(a,a),listOf(a.copy()),listOf(a,collision),listOf(a,oversized),
            listOf(a,b.copy(sizeBytes=null)),listOf(a,b.copy(displayName="../escape")))) {
            assertFalse(ZipCreation.admitted(bad,if (bad.first() === a && bad.size==2)
                DirectoryResult.Entries(listOf(a,bad[1]),true) else listing))
        }
        for (data in listOf(byteArrayOf(1,2),byteArrayOf(1,2,3,4))) reject {
            ZipCreation.create(listOf(a),listing,{ false },{ _,consume ->
                consume({ ByteArrayInputStream(data) },{ false },3)
            }) { _,_ -> fail("Must not publish") }
        }
        reject {
            ZipCreation.create(listOf(a),listing,{ false },{ _,consume ->
                consume({ error("Must not open") },{ true },3)
            }) { _,_ -> fail("Must not publish") }
        }
        reject {
            ZipCreation.create(listOf(a),listing,{ false },{ _,consume ->
                consume({ ByteArrayInputStream(byteArrayOf(1,2,3)) },{ false },3)
                throw IOException("Provider post-check failed")
            }) { _,_ -> fail("Must not publish") }
        }
    }
}
