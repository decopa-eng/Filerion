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
            assertEquals(GitLooseObject.Observation("blob",3,hash),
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
