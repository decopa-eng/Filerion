package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Test

class SplitMergeTest {
    private fun rejected(action: () -> Unit) {
        try { action(); error("Expected IOException") } catch (_: IOException) { }
    }
    private class Stages {
        val parts = mutableMapOf<Int,ByteArrayOutputStream>()
        fun create(i: Int) = ByteArrayOutputStream().also { check(parts.put(i,it) == null) }
        fun open(i: Int) = ByteArrayInputStream(parts.getValue(i).toByteArray())
    }
    private fun split(bytes: ByteArray, stages: Stages, partBytes: Long = 3) =
        SplitMerge.split(bytes.size.toLong(),partBytes,{ ByteArrayInputStream(bytes) },stages::create,stages::open)

    @Test fun exactRoundTripIncludesEmptyAndUnevenFinalPart() {
        for (bytes in listOf(byteArrayOf(),byteArrayOf(1,2,3,4,5,6,7))) {
            val stages = Stages()
            val manifest = split(bytes,stages)
            val encoded = SplitMerge.encode(manifest)
            val decoded = SplitMerge.decode(encoded)
            check(SplitMerge.encode(decoded) == encoded)
            check(decoded.parts.map { it.bytes } == if (bytes.isEmpty()) listOf(0L) else listOf(3L,3L,1L))
            val output = ByteArrayOutputStream()
            SplitMerge.merge(decoded,stages::open,{ output },{ ByteArrayInputStream(output.toByteArray()) })
            check(output.toByteArray().contentEquals(bytes))
        }
    }

    @Test fun rejectsManifestSyntaxOrderAndBudgetBeforeOpeningStages() {
        val manifest = split(byteArrayOf(1,2,3,4,5,6,7),Stages())
        val lines = SplitMerge.encode(manifest).trimEnd('\n').split('\n')
        fun document(rows: List<String>) = rows.joinToString("\n",postfix="\n")
        for (bad in listOf(document(lines.dropLast(1)),document(lines.take(2)+listOf(lines[3],lines[2],lines[4])),
            document(lines.take(3)+listOf(lines[2],lines[4])),document(lines.toMutableList().apply { this[0] = "FILERION-PARTS-2" }),
            document(lines.toMutableList().apply { this[1] = "07 " + this[1].substringAfter(' ') }),
            document(lines.toMutableList().apply { this[2] += " ../secret" }),"x".repeat(8193))) {
            rejected { SplitMerge.decode(bad) }
        }
        rejected { SplitMerge.split(65,1,{ error("opened source") },{ error("stage") },{ error("readback") }) }
        rejected { SplitMerge.split(SplitMerge.MAX_BYTES+1,1,{ error("opened source") },{ error("stage") },{ error("readback") }) }
        val bad = SplitMerge.Manifest(manifest.bytes,manifest.partBytes,manifest.sha256,manifest.parts.reversed())
        rejected { SplitMerge.merge(bad,{ error("part") },{ error("stage") },{ error("readback") }) }
    }

    @Test fun rejectsCorruptionTruncationExcessReadbackAndCancellation() {
        val bytes = byteArrayOf(1,2,3,4,5,6,7)
        val stages = Stages()
        val manifest = split(bytes,stages)
        for (bad in listOf(byteArrayOf(1,2),byteArrayOf(1,2,3,4),byteArrayOf(1,2,9))) {
            val out = ByteArrayOutputStream()
            rejected { SplitMerge.merge(manifest,{ i -> if (i == 0) ByteArrayInputStream(bad) else stages.open(i) },
                { out },{ error("must not read back failed merge") }) }
        }
        val badWhole = SplitMerge.Manifest(manifest.bytes,manifest.partBytes,"0".repeat(64),manifest.parts)
        rejected { SplitMerge.merge(badWhole,stages::open,{ ByteArrayOutputStream() },{ error("readback") }) }
        rejected { SplitMerge.merge(manifest,stages::open,{ ByteArrayOutputStream() },{ ByteArrayInputStream(bytes.copyOf().apply { this[0]=9 }) }) }
        rejected { SplitMerge.merge(manifest,{ error("part") },{ error("stage") },{ error("readback") },{ true }) }
        for (source in listOf(bytes.copyOf(6),bytes.copyOf(8))) {
            val private = Stages()
            rejected { SplitMerge.split(7,3,{ ByteArrayInputStream(source) },private::create,private::open) }
        }
        val private = Stages()
        rejected { SplitMerge.split(7,3,{ ByteArrayInputStream(bytes) },private::create,{ ByteArrayInputStream(byteArrayOf(0,0,0)) }) }
        val retained = manifest.parts.toMutableList()
        val copied = SplitMerge.Manifest(manifest.bytes,manifest.partBytes,manifest.sha256,retained)
        retained.clear()
        check(copied.parts.size == 3)
    }
}
