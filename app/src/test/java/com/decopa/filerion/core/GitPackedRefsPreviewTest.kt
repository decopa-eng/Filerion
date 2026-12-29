package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class GitPackedRefsPreviewTest {
    private fun read(text: String): GitPackedRefsPreview.Observation {
        val bytes = text.toByteArray(Charsets.UTF_8)
        return GitPackedRefsPreview.read({ ByteArrayInputStream(bytes) },bytes.size.toLong())
    }
    private fun reject(action: () -> Unit) {
        try { action(); fail("Unsupported packed refs admitted") } catch (_: IOException) { }
    }

    @Test fun completeRestrictedReferenceListAndPeeledIdsRemainDeclarations() {
        for (width in listOf(40,64)) {
            val a = "a".repeat(width)
            val b = "b".repeat(width)
            val line = "$a refs/heads/main\n"
            val observed = read("# pack-refs with: peeled fully-peeled sorted \n"+line+
                "$a refs/remotes/origin/main\n$b refs/tags/v1\n^$a\n")
            assertEquals(width,observed.idWidth)
            assertEquals(listOf(GitPackedRefsPreview.Ref("refs/heads/main",a),
                GitPackedRefsPreview.Ref("refs/remotes/origin/main",a),
                GitPackedRefsPreview.Ref("refs/tags/v1",b,a)),observed.refs)
            val unsorted = "$b refs/tags/v1\n"+line
            assertEquals(2,read(unsorted).refs.size)
            reject { read("# pack-refs with: sorted \n"+unsorted) }
            assertEquals(1,read(line.trimEnd()).refs.size)
            val max = (0 until GitPackedRefsPreview.MAX_REFS).joinToString("") { "$a refs/heads/b$it\n" }
            assertEquals(GitPackedRefsPreview.MAX_REFS,read(max).refs.size)
            for (bad in listOf(line+line,"^$a\n",line+"^$b\n^$a\n",
                "$a refs/heads/../x\n","$a refs/heads/a.lock\n","$a refs/heads/\n",
                "$a refs/heads/a b\n","$a refs/heads/é\n","$a HEAD\n",
                "0".repeat(width)+" refs/heads/main\n",line+"c".repeat(if(width==40)64 else 40)+" refs/heads/other\n",
                line+"# extra\n",line+"\n",line.replace("\n","\r\n"),
                "# pack-refs with: unsupported\n"+line,max+"$a refs/heads/extra\n"))
                reject { read(bad) }
        }
        assertEquals(GitPackedRefsPreview.Observation(emptyList(),null),read(""))
        assertEquals(0,read("# pack-refs with: peeled \n").refs.size)
    }

    @Test fun exactObservedSelectionAndBoundedReadFailClosed() {
        val row = DirectoryEntry("ref","packed-refs","application/octet-stream",null,null)
        val scope = DirectoryResult.Entries(listOf(row),true)
        val directory = DirectoryEntry("git",".git","vnd.android.document/directory",null,null)
        val trail = requireNotNull(FolderTrail.root().enter(directory,DirectoryResult.Entries(listOf(directory),true)))
        assertTrue(GitPackedRefsPreview.eligible(row,scope,trail))
        assertFalse(GitPackedRefsPreview.eligible(row.copy(),scope,trail))
        assertFalse(GitPackedRefsPreview.eligible(row,scope.copy(entries=listOf(row,row)),trail))
        assertFalse(GitPackedRefsPreview.eligible(row,scope,FolderTrail.root()))
        val tooLarge = row.copy(sizeBytes=GitPackedRefsPreview.MAX_BYTES.toLong()+1)
        assertFalse(GitPackedRefsPreview.eligible(tooLarge,scope.copy(entries=listOf(tooLarge)),trail))
        val bytes = ("a".repeat(40)+" refs/heads/main\n").toByteArray()
        reject { GitPackedRefsPreview.read({ error("Must not open") },GitPackedRefsPreview.MAX_BYTES.toLong()+1) }
        reject { GitPackedRefsPreview.read({ ByteArrayInputStream(bytes) },bytes.size.toLong()-1) }
        reject { GitPackedRefsPreview.read({ ByteArrayInputStream(bytes) },bytes.size.toLong()+1) }
        var closed=false
        reject { GitPackedRefsPreview.read({
            object : ByteArrayInputStream(bytes) {
                override fun close() { closed=true; super.close() }
            }
        },null,{ closed }) }
        assertTrue(closed)
        reject { GitPackedRefsPreview.read({ ByteArrayInputStream(ByteArray(GitPackedRefsPreview.MAX_BYTES+1){97}) },null) }
    }
}
