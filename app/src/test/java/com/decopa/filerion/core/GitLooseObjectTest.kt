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
