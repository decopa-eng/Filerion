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

    @Test fun readOnlyPlanMatchesVerifiedSplitAndRejectsChangedScopeOrLength() {
        val bytes = ByteArray(SplitManifestPreview.PART_BYTES.toInt()+3) { (it % 251).toByte() }
        val entry = DirectoryEntry("id","file.bin","application/octet-stream",bytes.size.toLong(),null)
        val snapshot = DirectoryResult.Entries(listOf(entry),true)
        var opens = 0
        val plan = SplitManifestPreview.readObserved(entry,snapshot,entry.sizeBytes,{
            opens++
            ByteArrayInputStream(bytes)
        },{ false })
        check(opens == 1)
        val expected = split(bytes,Stages(),SplitManifestPreview.PART_BYTES)
        check(SplitMerge.encode(plan) == SplitMerge.encode(expected))
        check(plan.parts.map { it.bytes } == listOf(SplitManifestPreview.PART_BYTES,3L))
        val empty = SplitMerge.inspect(0,SplitManifestPreview.PART_BYTES,{ ByteArrayInputStream(byteArrayOf()) })
        check(empty.parts.single().bytes == 0L)
        rejected { SplitManifestPreview.readObserved(entry,snapshot,null,{ error("opened") },{ false }) }
        rejected { SplitManifestPreview.readObserved(entry,snapshot,0,{ error("opened") },{ false }) }
        rejected { SplitManifestPreview.readObserved(entry.copy(),snapshot,entry.sizeBytes,{ error("opened") },{ false }) }
        val unknown = entry.copy(sizeBytes=null)
        rejected { SplitManifestPreview.readObserved(unknown,DirectoryResult.Entries(listOf(unknown),true),
            entry.sizeBytes,{ error("opened") },{ false }) }
        rejected { SplitMerge.inspect(3,2,{ ByteArrayInputStream(byteArrayOf(1,2)) }) }
        rejected { SplitMerge.inspect(2,2,{ ByteArrayInputStream(byteArrayOf(1,2,3)) }) }
        rejected { SplitMerge.inspect(3,2,{ error("opened") },{ true }) }
    }

    @Test fun capturesOnlySelectedPartAfterWholeManifestAgreementAndClearsFailures() {
        val partBytes = SplitManifestPreview.PART_BYTES
        val bytes = ByteArray(partBytes.toInt()+3) { (it % 251).toByte() }
        val entry = DirectoryEntry("id","file.bin","application/octet-stream",bytes.size.toLong(),null)
        val listing = DirectoryResult.Entries(listOf(entry),true)
        val manifest = SplitMerge.inspect(bytes.size.toLong(),partBytes,{ ByteArrayInputStream(bytes) })
        val selected = ByteArray(3)
        SplitManifestPreview.captureObserved(entry,listing,entry.sizeBytes,manifest,1,selected,
            { ByteArrayInputStream(bytes) },{ false })
        check(selected.contentEquals(bytes.takeLast(3).toByteArray()))
        fun fail(action: () -> Unit) {
            selected.fill(7)
            rejected(action)
            check(selected.all { it == 0.toByte() })
        }
        fail { SplitManifestPreview.captureObserved(entry,listing,entry.sizeBytes,manifest,1,selected,
            { ByteArrayInputStream(bytes.copyOf().apply { this[0]=99 }) },{ false }) }
        val badWhole = SplitMerge.Manifest(manifest.bytes,manifest.partBytes,"0".repeat(64),manifest.parts)
        fail { SplitMerge.capturePart(badWhole,1,selected,{ ByteArrayInputStream(bytes) }) }
        fail { SplitManifestPreview.captureObserved(entry,listing,null,manifest,1,selected,
            { error("opened") },{ false }) }
        fail { SplitManifestPreview.captureObserved(entry.copy(),listing,entry.sizeBytes,manifest,1,selected,
            { error("opened") },{ false }) }
        fail { SplitMerge.capturePart(manifest,99,selected,{ error("opened") }) }
        fail { SplitMerge.capturePart(manifest,1,selected,{ error("opened") },{ true }) }
        fail { SplitMerge.capturePart(manifest,1,selected,{
            object : ByteArrayInputStream(bytes) {
                override fun close() { throw IOException("source close failed") }
            }
        }) }
        fail { SplitMerge.capturePart(manifest,1,selected,{ ByteArrayInputStream(bytes.copyOf(bytes.size-1)) }) }
        fail { SplitMerge.capturePart(manifest,1,selected,{ ByteArrayInputStream(bytes.copyOf(bytes.size+1)) }) }
    }

    @Test fun manifestExportUsesCanonicalBytesAndPlanBoundPortableNames() {
        val bytes = byteArrayOf(1,2,3,4,5,6,7)
        val plan = SplitMerge.inspect(7,3,{ ByteArrayInputStream(bytes) })
        val export = SplitManifestExport.from(plan)
        val encoded = SplitMerge.encode(plan)
        val body = export.open().use { it.readBytes() }
        check(body.contentEquals(encoded.toByteArray(Charsets.US_ASCII)))
        val expected = StagedCopy.hashExact({ ByteArrayInputStream(body) },body.size.toLong(),
            ByteArray(8192),{ false })
        check(export.evidence == expected)
        check(export.name == "filerion-" + expected.sha256 + ".parts")
        check(export.partName(0) == "filerion-" + expected.sha256 + "-part-001.bin")
        check(export.partName(2).endsWith("-part-003.bin"))
        check(listOf(export.name,export.partName(0),export.partName(2)).all {
            DestinationNamePolicy.rejection(it) == null
        })
        rejected { export.partName(-1) }
        rejected { export.partName(3) }
        export.requireUnchanged(SplitMerge.decode(encoded))
        val otherLayout = SplitMerge.inspect(7,4,{ ByteArrayInputStream(bytes) })
        check(SplitManifestExport.from(otherLayout).name != export.name)
        rejected { export.requireUnchanged(otherLayout) }
        val changed = SplitMerge.inspect(7,3,{ ByteArrayInputStream(bytes.copyOf().apply { this[0]=9 }) })
        rejected { export.requireUnchanged(changed) }
        check(export.open().use { it.readBytes() }.contentEquals(body))
    }

    @Test fun orderedImportedSetRequiresUniqueExactRowsAndWholeDigestAfterAllScopeChecks() {
        val bytes = byteArrayOf(1,2,3,4,5,6,7)
        val manifest = SplitMerge.inspect(7,3,{ ByteArrayInputStream(bytes) })
        val manifestEntry = DirectoryEntry("manifest","plan.parts","text/plain",200,null)
        val entries = listOf(
            DirectoryEntry("a","renamed-a","application/octet-stream",3,null),
            DirectoryEntry("b","renamed-b","application/octet-stream",null,null),
            DirectoryEntry("c","renamed-c","application/octet-stream",1,null))
        val listing = DirectoryResult.Entries(listOf(manifestEntry)+entries,true)
        val contents = mapOf("a" to byteArrayOf(1,2,3),"b" to byteArrayOf(4,5,6),"c" to byteArrayOf(7))
        fun candidates(scope: DirectoryResult.Entries = listing, selected: DirectoryEntry = manifestEntry) =
            SplitManifestImport.candidateRows(selected,scope,manifest)
        check(candidates().zip(entries).all { (a,b) -> a === b } && candidates().size == entries.size)
        val wrongSize = DirectoryEntry("wrong","wrong.bin","application/octet-stream",2,null)
        val folder = DirectoryEntry("folder","folder","vnd.android.document/directory",null,null)
        val unknownType = DirectoryEntry("unknown","unknown",null,null,null)
        val enriched = listing.copy(entries=listing.entries+listOf(wrongSize,folder,unknownType))
        check(candidates(enriched) == entries)
        val ambiguous = enriched.copy(entries=enriched.entries+listOf(entries[0].copy(),entries[0].copy()))
        check(candidates(ambiguous) == entries.drop(1))
        check(!SplitManifestImport.setEligible(manifestEntry,entries,ambiguous,manifest))
        check(candidates(listing.copy(entries=listing.entries+manifestEntry.copy())).isEmpty())
        check(candidates(selected=manifestEntry.copy()).isEmpty())
        check(candidates(listing.copy(complete=false)).isEmpty())
        val atCap = listing.copy(entries=listing.entries+
            List(DirectoryListing.MAX_ENTRIES-listing.entries.size) { i ->
                DirectoryEntry("extra-$i","extra-$i","application/octet-stream",2,null)
            })
        check(candidates(atCap) == entries)
        check(SplitManifestImport.setEligible(manifestEntry,entries,atCap,manifest))
        val overCap = atCap.copy(entries=atCap.entries+wrongSize)
        check(candidates(overCap).isEmpty())
        check(!SplitManifestImport.setEligible(manifestEntry,entries,overCap,manifest))
        val opened = mutableListOf<String>()
        fun verify(selected: List<DirectoryEntry> = entries, scope: DirectoryResult.Entries = listing,
                   plan: SplitMerge.Manifest = manifest, payload: Map<String,ByteArray> = contents,
                   lateFailure: Boolean = false, duplicateCall: Boolean = false, omit: Boolean = false,
                   cancelled: () -> Boolean = { false }): Boolean {
            opened.clear()
            return SplitManifestImport.verifySetObserved(manifestEntry,selected,scope,plan,{ row, consume ->
                if (!omit) {
                    val open = {
                        opened.add(row.documentId)
                        ByteArrayInputStream(payload.getValue(row.documentId))
                    }
                    consume(row.sizeBytes,open,{ false })
                    if (duplicateCall) try { consume(row.sizeBytes,open,{ false }) } catch (_: IOException) { }
                }
                if (lateFailure && row === entries.last()) throw IOException("Late scope failure")
            },cancelled)
        }
        check(verify())
        check(opened == listOf("a","b","c"))
        check(!verify(selected=listOf(entries[1],entries[0],entries[2])))
        check(opened == listOf("b"))
        check(!verify(plan=SplitMerge.Manifest(7,3,"0".repeat(64),manifest.parts)))
        check(opened.size == 3)
        check(!verify(payload=contents + ("b" to byteArrayOf(4,5,9))))
        rejected { verify(payload=contents + ("b" to byteArrayOf(4,5))) }
        rejected { verify(payload=contents + ("b" to byteArrayOf(4,5,6,7))) }
        rejected { verify(selected=listOf(entries[0],entries[0],entries[2])) }
        check(opened.isEmpty())
        rejected { verify(selected=entries.dropLast(1)) }
        check(opened.isEmpty())
        rejected { verify(selected=listOf(entries[0].copy(),entries[1],entries[2])) }
        check(opened.isEmpty())
        rejected { verify(scope=listing.copy(complete=false)) }
        check(opened.isEmpty())
        rejected { verify(lateFailure=true) }
        rejected { verify(duplicateCall=true) }
        rejected { verify(omit=true) }
        rejected { verify(cancelled={ true }) }
        check(opened.isEmpty())
        rejected {
            SplitManifestImport.verifySetObserved(manifestEntry,entries,listing,manifest,{ row, consume ->
                consume(if (row === entries[1]) 2L else row.sizeBytes,{ ByteArrayInputStream(contents.getValue(row.documentId)) },{ false })
            })
        }
        rejected {
            SplitManifestImport.verifySetObserved(manifestEntry,entries,listing,manifest,{ row, consume ->
                consume(row.sizeBytes,{ object : ByteArrayInputStream(contents.getValue(row.documentId)) {
                    override fun close() { throw IOException("close failed") }
                } },{ false })
            })
        }
        val empty = SplitMerge.inspect(0,1,{ ByteArrayInputStream(byteArrayOf()) })
        val zero = entries[0].copy(sizeBytes=0)
        check(SplitManifestImport.verifySetObserved(manifestEntry,listOf(zero),
            DirectoryResult.Entries(listOf(manifestEntry,zero),true),empty,{ _,consume ->
                consume(0,{ ByteArrayInputStream(byteArrayOf()) },{ false })
            }))
    }

    @Test fun importedPartComparisonChecksExplicitRowLengthDigestAndClosure() {
        val bytes = byteArrayOf(1,2,3,4,5,6,7)
        val manifest = SplitMerge.inspect(7,3,{ ByteArrayInputStream(bytes) })
        val manifestEntry = DirectoryEntry("manifest","plan.parts","text/plain",200,null)
        val part = DirectoryEntry("part","renamed.bin","application/octet-stream",3,null)
        val listing = DirectoryResult.Entries(listOf(manifestEntry,part),true)
        fun verify(payload: ByteArray = byteArrayOf(4,5,6), observed: Long? = 3,
                   selected: DirectoryEntry = part, scope: DirectoryResult.Entries = listing,
                   index: Int = 1, open: () -> java.io.InputStream = { ByteArrayInputStream(payload) },
                   cancelled: () -> Boolean = { false }): Boolean =
            SplitManifestImport.verifyPartObserved(manifestEntry,selected,scope,observed,manifest,index,open,cancelled)
        var captured: ByteArray? = null
        check(verify(open={ object : ByteArrayInputStream(byteArrayOf(4,5,6)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                captured = b
                return super.read(b,off,len)
            }
        } }))
        check(requireNotNull(captured).size == 4)
        check(requireNotNull(captured).all { it == 0.toByte() })
        check(!verify(payload=byteArrayOf(4,5,9)))
        check(!verify(index=0))
        rejected { verify(payload=byteArrayOf(4,5)) }
        rejected { verify(open={ object : ByteArrayInputStream(byteArrayOf(4,5,6,7)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                captured = b
                return super.read(b,off,len)
            }
        } }) }
        check(requireNotNull(captured).size == 4)
        check(requireNotNull(captured).all { it == 0.toByte() })
        rejected { verify(observed=2,open={ error("opened") }) }
        rejected { verify(selected=part.copy(),open={ error("opened") }) }
        rejected { verify(scope=listing.copy(complete=false),open={ error("opened") }) }
        rejected { verify(selected=manifestEntry,observed=200,open={ error("opened") }) }
        rejected { verify(index=9,open={ error("opened") }) }
        rejected { verify(scope=DirectoryResult.Entries(listOf(manifestEntry,part,part.copy()),true),
            open={ error("opened") }) }
        rejected { verify(cancelled={ true },open={ error("opened") }) }
        rejected { verify(open={ object : ByteArrayInputStream(byteArrayOf(4,5,6)) {
            override fun close() { throw IOException("close failed") }
        } }) }
        val unknown = part.copy(sizeBytes=null)
        check(verify(observed=null,selected=unknown,scope=DirectoryResult.Entries(listOf(manifestEntry,unknown),true)))
        val empty = SplitMerge.inspect(0,1,{ ByteArrayInputStream(byteArrayOf()) })
        val zero = part.copy(sizeBytes=0)
        check(SplitManifestImport.verifyPartObserved(manifestEntry,zero,
            DirectoryResult.Entries(listOf(manifestEntry,zero),true),0,empty,0,{ ByteArrayInputStream(byteArrayOf()) }))
    }

    @Test fun importedManifestRequiresExactBoundedCanonicalAsciiObservation() {
        val plan = SplitMerge.inspect(7,3,{ ByteArrayInputStream(byteArrayOf(1,2,3,4,5,6,7)) })
        val text = SplitMerge.encode(plan)
        val bytes = text.toByteArray(Charsets.US_ASCII)
        val entry = DirectoryEntry("id","sample.parts","text/plain",bytes.size.toLong(),null)
        val listing = DirectoryResult.Entries(listOf(entry),true)
        fun read(payload: ByteArray = bytes, size: Long? = entry.sizeBytes) =
            SplitManifestImport.readObserved(entry,listing,size,{ ByteArrayInputStream(payload) })
        check(SplitMerge.encode(read()) == text)
        rejected { read(size=null) }
        rejected { read(size=entry.sizeBytes!!+1) }
        rejected { read(bytes.copyOf(bytes.size-1)) }
        rejected { read(bytes+byteArrayOf(10)) }
        rejected { read(bytes.copyOf().apply { this[0]=0xff.toByte() }) }
        rejected { read(bytes.copyOf().apply { this[0]=13 }) }
        val unknown = entry.copy(sizeBytes=null)
        val unknownListing = DirectoryResult.Entries(listOf(unknown),true)
        check(SplitMerge.encode(SplitManifestImport.readObserved(unknown,unknownListing,null,
            { ByteArrayInputStream(bytes) })) == text)
        rejected { SplitManifestImport.readObserved(unknown,unknownListing,null,
            { ByteArrayInputStream(ByteArray(8193)) }) }
        rejected { SplitManifestImport.readObserved(unknown,unknownListing,8193,
            { error("opened oversized manifest") }) }
        rejected { SplitManifestImport.readObserved(entry.copy(),listing,entry.sizeBytes,{ error("opened foreign row") }) }
        rejected { SplitManifestImport.readObserved(entry,listing,entry.sizeBytes,{
            object : ByteArrayInputStream(bytes) {
                override fun close() { throw IOException("manifest close failed") }
            }
        }) }
        rejected { SplitManifestImport.readObserved(entry,listing,entry.sizeBytes,
            { error("opened cancelled manifest") },{ true }) }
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
