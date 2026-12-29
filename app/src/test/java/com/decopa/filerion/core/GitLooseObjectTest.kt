package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.DeflaterOutputStream
import org.junit.Assert.*
import org.junit.Test

class GitLooseObjectTest {
    private fun compressed(raw: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        DeflaterOutputStream(out).use { it.write(raw) }
        return out.toByteArray()
    }
    private fun id(raw: ByteArray, algorithm: String) = MessageDigest.getInstance(algorithm)
        .digest(raw).joinToString("") { "%02x".format(java.util.Locale.ROOT,it.toInt() and 255) }
    private fun reject(action: () -> Unit) {
        try { action(); fail("Invalid Git object admitted") } catch (_: IOException) { }
    }

    @Test fun verifiesBothObjectFormatsAndRejectsCorruptionWithoutTrustClaim() {
        val raw = "blob 3\u0000abc".toByteArray()
        val encoded = compressed(raw)
        for (algorithm in listOf("SHA-1","SHA-256")) {
            val hash = id(raw,algorithm)
            assertEquals(GitLooseObject.Observation("blob",3,hash,blobText="abc"),
                GitLooseObject.read(hash,encoded.size.toLong(),{ ByteArrayInputStream(encoded) }))
            reject { GitLooseObject.read("a".repeat(hash.length),null,{ ByteArrayInputStream(encoded) }) }
            reject { GitLooseObject.read(hash,null,{ ByteArrayInputStream(encoded+byteArrayOf(0)) }) }
            reject { GitLooseObject.read(hash,null,{ ByteArrayInputStream(encoded.copyOf(encoded.size-1)) }) }
            reject { GitLooseObject.read(hash,encoded.size.toLong()+1,{ ByteArrayInputStream(encoded) }) }
        }
        for (bad in listOf("unknown 3\u0000abc","blob 03\u0000abc","blob 4\u0000abc",
            "blob 2\u0000abc","blob 4194305\u0000","blob 0","blob -1\u0000")) {
            val bytes = bad.toByteArray()
            reject { GitLooseObject.read(id(bytes,"SHA-256"),null,{ ByteArrayInputStream(compressed(bytes)) }) }
        }
        // Digest success alone does not imply that commit headers are supported.
        for (algorithm in listOf("SHA-1","SHA-256")) {
            val width = if (algorithm == "SHA-1") 40 else 64
            val tree = "b".repeat(width)
            val parent = "c".repeat(width)
            fun inspect(payload: String): GitLooseObject.Observation {
                val body = payload.toByteArray(Charsets.UTF_8)
                val objectBytes = ("commit "+body.size+"\u0000").toByteArray()+body
                return GitLooseObject.read(id(objectBytes,algorithm),null,
                    { ByteArrayInputStream(compressed(objectBytes)) })
            }
            val author = "author Synthetic <test@example.invalid> 0 +0000\n"
            assertEquals(GitLooseObject.CommitLinks(tree,listOf(parent)),
                inspect("tree $tree\nparent $parent\n"+author+"\nmessage").commitLinks)
            assertEquals(GitLooseObject.CommitLinks(tree,emptyList()),
                inspect("tree $tree\n"+author).commitLinks)
            for (bad in listOf("tree $tree\nparent $parent\nparent $parent\n"+author,
                "tree $tree\nparent "+"d".repeat(width-1)+"\n"+author,
                "tree $tree\nparent "+"0".repeat(width)+"\n"+author,
                "tree $tree\n"+"parent $parent\n".repeat(17)+author,
                "tree $tree\n","tree $tree\nauthor \n")) {
                assertNull(inspect(bad).commitLinks)
            }
        }
        var closed = false
        reject { GitLooseObject.read(id(raw,"SHA-1"),null,{
            object : ByteArrayInputStream(encoded) {
                override fun close() { closed=true; super.close() }
            }
        },{ closed }) }
        assertTrue(closed)
        reject { GitLooseObject.read(id(raw,"SHA-1"),GitLooseObject.MAX_COMPRESSED.toLong()+1,{ error("Must not open") }) }
    }

    @Test fun completeSmallTreesShowDeclaredEntriesWithoutResolvingIds() {
        for (algorithm in listOf("SHA-1","SHA-256")) {
            val width = if (algorithm == "SHA-1") 20 else 32
            val child = ByteArray(width) { 0xab.toByte() }
            fun entry(mode: String, name: String, objectId: ByteArray = child) =
                ("$mode $name\u0000").toByteArray(Charsets.UTF_8)+objectId
            fun inspect(body: ByteArray): GitLooseObject.Observation {
                val raw = ("tree "+body.size+"\u0000").toByteArray()+body
                val encoded = compressed(raw)
                return GitLooseObject.read(id(raw,algorithm),encoded.size.toLong(),{ ByteArrayInputStream(encoded) })
            }
            val entries = listOf("40000" to "src","100644" to "rapor-ç.txt",
                "100755" to "run","120000" to "link","160000" to "module")
            val valid = entries.fold(ByteArray(0)) { bytes, (mode,name) -> bytes+entry(mode,name) }
            assertEquals(entries.map { (mode,name) -> GitLooseObject.TreeEntry(mode,name,"ab".repeat(width)) },
                inspect(valid).treeEntries)
            assertEquals(emptyList<GitLooseObject.TreeEntry>(),inspect(ByteArray(0)).treeEntries)
            val max = (0 until GitLooseObject.MAX_TREE_ENTRIES).fold(ByteArray(0)) { bytes,i ->
                bytes+entry("100644","file$i")
            }
            assertEquals(GitLooseObject.MAX_TREE_ENTRIES,inspect(max).treeEntries?.size)
            for (bad in listOf(entry("100664","file"),entry("100644","../file"),
                entry("100644",""),entry("100644","a")+entry("100644","A"),
                entry("100644","file",ByteArray(width)),valid.copyOf(valid.size-1),
                "100644 ".toByteArray()+byteArrayOf(0xff.toByte(),0)+child,
                max+entry("100644","extra"),ByteArray(GitLooseObject.MAX_TREE_BYTES+1))) {
                val observed = inspect(bad)
                assertEquals("tree",observed.type)
                assertEquals(bad.size.toLong(),observed.bytes)
                assertNull(observed.treeEntries)
            }
        }
    }

    @Test fun smallVerifiedBlobsPreviewOnlyCompleteLiteralUtf8() {
        for (algorithm in listOf("SHA-1","SHA-256")) {
            fun inspect(body: ByteArray): GitLooseObject.Observation {
                val raw = ("blob "+body.size+"\u0000").toByteArray()+body
                val encoded = compressed(raw)
                return GitLooseObject.read(id(raw,algorithm),encoded.size.toLong(),{ ByteArrayInputStream(encoded) })
            }
            val literal = "<script>doNotRun()</script>\nTürkçe"
            assertEquals(literal,inspect(literal.toByteArray(Charsets.UTF_8)).blobText)
            assertEquals("",inspect(ByteArray(0)).blobText)
            assertEquals("x".repeat(GitLooseObject.MAX_BLOB_TEXT_BYTES),
                inspect(ByteArray(GitLooseObject.MAX_BLOB_TEXT_BYTES) { 120 }).blobText)
            for (bad in listOf(byteArrayOf(0),byteArrayOf(0xff.toByte()),
                ByteArray(GitLooseObject.MAX_BLOB_TEXT_BYTES+1) { 120 })) {
                val observed = inspect(bad)
                assertEquals(bad.size.toLong(),observed.bytes)
                assertNull(observed.blobText)
            }
        }
    }

    @Test fun expectedIdOnlyFromObservedLooseObjectShapeAndExactRow() {
        val hash = "ab"+"c".repeat(38)
        var trail = FolderTrail.root()
        for ((i,name) in listOf(".git","objects","ab").withIndex()) {
            val folder = DirectoryEntry("dir-$i",name,"vnd.android.document/directory",null,null)
            trail = requireNotNull(trail.enter(folder,DirectoryResult.Entries(listOf(folder),true)))
        }
        val file = DirectoryEntry("file",hash.drop(2),"application/octet-stream",null,null)
        val listing = DirectoryResult.Entries(listOf(file),true)
        assertEquals(hash,GitLooseObject.expectedId(file,listing,trail))
        assertNull(GitLooseObject.expectedId(file.copy(),listing,trail))
        assertNull(GitLooseObject.expectedId(file,listing.copy(entries=listOf(file,file)),trail))
        assertNull(GitLooseObject.expectedId(file,listing,FolderTrail.root()))
        val bad = file.copy(displayName="x".repeat(38))
        assertNull(GitLooseObject.expectedId(bad,listing.copy(entries=listOf(bad)),trail))
    }
}
