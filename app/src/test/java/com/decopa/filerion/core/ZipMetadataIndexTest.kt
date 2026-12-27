package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ZipMetadataIndexTest {
    @get:Rule val temp = TemporaryFolder()
    private fun archive(names: List<String>, comment: String = ""): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.setComment(comment)
            for (name in names) {
                zip.putNextEntry(ZipEntry(name))
                if (!name.endsWith('/')) zip.write(byteArrayOf(1,2,3))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
    private fun path(bytes: ByteArray): Path = Files.write(temp.newFile().toPath(),bytes)
    private fun index(bytes: ByteArray) = ZipMetadataIndex.readPrivate(path(bytes))
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }
    private fun central(bytes: ByteArray): Int {
        val p = bytes.size-6
        return (bytes[p].toInt() and 255) or ((bytes[p+1].toInt() and 255) shl 8) or
            ((bytes[p+2].toInt() and 255) shl 16) or ((bytes[p+3].toInt() and 255) shl 24)
    }

    @Test fun emptyAndNormalArchive() {
        assertTrue(index(archive(emptyList())).isEmpty())
        val rows = index(archive(listOf("folder/","folder/file.txt","Türkçe.txt")))
        assertEquals(listOf("folder/","folder/file.txt","Türkçe.txt"), rows.map { it.name })
        assertTrue(rows.first().directory)
        assertEquals(3L, rows[1].bytes)
        assertEquals(8, rows[1].method)
    }
    @Test fun explicitDirectoryAfterImplicitIsAllowed() {
        assertEquals(2,index(archive(listOf("dir/file","dir/"))).size)
    }
    @Test fun maximumEntryAndCommentBounds() {
        assertEquals(512,index(archive(List(512) { "f$it" })).size)
        assertEquals(1,index(archive(listOf("file"),"x".repeat(65535))).size)
        reject { index(archive(List(513) { "f$it" })) }
    }
    @Test fun traversalAndNonportableNamesRejected() {
        for (name in listOf("../file","/file","C:/file","dir\\file","dir//file","dir/./file","CON","a\u202e.txt"))
            reject { index(archive(listOf(name))) }
    }
    @Test fun caseCompatibilityAndPrefixCollisionsRejected() {
        for (names in listOf(listOf("A","a"),listOf("Ａ","A"),listOf("a","a/b"),
            listOf("a/b","a"),listOf("Dir/x","dir/y"),listOf("a/","a")))
            reject { index(archive(names)) }
    }
    @Test fun depthAndComponentBounds() {
        reject { index(archive(listOf(List(33) {"a"}.joinToString("/")))) }
        reject { index(archive(listOf("x".repeat(256)))) }
    }
    @Test fun deepSharedPrefixesStayDistinctAndCaseAliasesFail() {
        val prefix = List(31) { "d$it" }.joinToString("/")
        assertEquals(512,index(archive(List(512) { "$prefix/f$it" })).size)
        reject { index(archive(listOf("$prefix/a", "$prefix/A"))) }
    }

    @Test fun invalidEndAndCentralSignature() {
        val bytes = archive(listOf("file"))
        reject { index(bytes.copyOf(bytes.size-1)) }
        reject { index(bytes.copyOf().also { it[central(it)] = 0 }) }
        reject { index(bytes.copyOf().also { it[it.size-18] = 1 }) }
    }
    @Test fun encryptedUnsupportedMethodAndZip64Rejected() {
        val bytes = archive(listOf("file"))
        reject { index(bytes.copyOf().also { it[central(it)+8] = 1 }) }
        reject { index(bytes.copyOf().also { it[central(it)+10] = 99 }) }
        reject { index(bytes.copyOf().also { for(i in 20..23) it[central(it)+i] = -1 }) }
    }
    @Test fun symlinkAndInvalidEncodingRejected() {
        val bytes = archive(listOf("file"))
        reject { index(bytes.copyOf().also { it[central(it)+41] = 0xa0.toByte() }) }
        reject { index(bytes.copyOf().also { it[central(it)+46] = 0xff.toByte() }) }
    }
    @Test fun cancellationAndNonregularStageRejected() {
        val p = path(archive(listOf("file")))
        reject { ZipMetadataIndex.readPrivate(p) { true } }
        val link = p.resolveSibling("link")
        Files.createSymbolicLink(link,p)
        reject { ZipMetadataIndex.readPrivate(link) }
    }
    @Test fun receiptBoundIndexDoesNotMutateCheckpointOrPayload() {
        val bytes = archive(listOf("dir/file"))
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(UUID.randomUUID(), { ByteArrayInputStream(bytes) },bytes.size.toLong())
        val before = stager.checkpoint(receipt.operationId)
        assertEquals("dir/file",stager.inspectZip(receipt).single().name)
        assertEquals(before,stager.checkpoint(receipt.operationId))
        assertArrayEquals(bytes,Files.readAllBytes(root.resolve("${receipt.operationId}.stage")))
    }
    @Test fun tamperedOrUnownedReceiptCannotBeIndexed() {
        val bytes = archive(listOf("file"))
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val receipt = stager.stage(UUID.randomUUID(), { ByteArrayInputStream(bytes) },bytes.size.toLong())
        reject { stager.inspectZip(receipt.copy(operationId=UUID.randomUUID())) }
        Files.write(root.resolve("${receipt.operationId}.stage"),bytes.copyOf().also { it[0] = 0 })
        reject { stager.inspectZip(receipt) }
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(receipt.operationId)?.progress?.phase)
    }
}
