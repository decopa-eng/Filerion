package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class GitHeadPreviewTest {
    private fun read(s: String) = GitHeadPreview.read({ ByteArrayInputStream(s.toByteArray()) })
    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected HEAD") } catch (_: IOException) { }
    }

    @Test fun branchAndDetachedIdentifiersAreObservationsOnly() {
        assertEquals(GitHeadPreview.Head(GitHeadPreview.Kind.BRANCH_REFERENCE,"feature/a-1"),
            read("ref: refs/heads/feature/a-1\n"))
        for (length in listOf(40,64)) {
            val hash="a".repeat(length)
            assertEquals(GitHeadPreview.Head(GitHeadPreview.Kind.DETACHED_OBJECT_ID,hash),read(hash))
        }
        for (invalid in listOf("ref: refs/heads/../a","ref: refs/heads/a//b",
            "ref: refs/heads/a.lock","ref: refs/heads/.hidden","ref: refs/heads/-x",
            "ref: refs/heads/a.","ref: refs/heads/a@{b","ref: refs/tags/a",
            "ref: refs/heads/a b","ref: refs/heads/a\nextra","ref: refs/heads/\u202eb",
            "gitdir: /tmp/other","a".repeat(39),"0".repeat(40),"a".repeat(1025),
            "ref: refs/heads/a\r\n")) denied { read(invalid) }
    }

    @Test fun boundedReadEligibilityAndCancellationFailClosed() {
        val file=DirectoryEntry("id","HEAD","application/octet-stream",null,null)
        val listing=DirectoryResult.Entries(listOf(file),true)
        assertTrue(GitHeadPreview.eligible(file,listing))
        assertFalse(GitHeadPreview.eligible(file.copy(),listing))
        val other=file.copy(displayName="config")
        assertFalse(GitHeadPreview.eligible(other,DirectoryResult.Entries(listOf(other),true)))
        var consumed=0
        var closed=false
        denied { GitHeadPreview.read({
            object : InputStream() {
                override fun read() = error("Bulk read expected")
                override fun read(b: ByteArray,off: Int,len: Int): Int {
                    b.fill(97,off,off+len); consumed+=len; return len
                }
                override fun close() { closed=true }
            }
        }) }
        assertEquals(GitHeadPreview.MAX_BYTES+1,consumed)
        assertTrue(closed)
        denied { GitHeadPreview.read({ error("Must not open") },{ true }) }
        var stopped=false
        denied { GitHeadPreview.read({
            object : ByteArrayInputStream("ref: refs/heads/main\n".toByteArray()) {
                override fun close() { stopped=true; super.close() }
            }
        },{ stopped }) }
        denied { GitHeadPreview.read({
            object : ByteArrayInputStream("ref: refs/heads/main\n".toByteArray()) {
                override fun close() { throw IOException("Synthetic close failure") }
            }
        }) }
    }
}
