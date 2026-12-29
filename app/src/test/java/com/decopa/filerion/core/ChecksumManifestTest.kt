package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class ChecksumManifestTest {
    private val digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val evidence = StagedCopyEvidence(3,digest)
    private val entry = DirectoryEntry("id","report.txt","text/plain",3,null)
    private val snapshot = DirectoryResult.Entries(listOf(entry),true)
    private fun compare(input: String) = ChecksumManifest.compare(evidence,entry,snapshot,input)
    private fun line(name: String, hash: String=digest) = "$hash  $name"

    @Test fun onlyExactSelectedBasenameIsComparedAndOtherRowsNeverGrantAuthority() {
        assertEquals(ChecksumManifest.Outcome.MATCH,compare(line("other.txt")+"\r\n"+
            digest.uppercase(java.util.Locale.ROOT)+" *report.txt\r\n"))
        assertEquals(ChecksumManifest.Outcome.MISMATCH,compare(line("report.txt","0".repeat(64))))
        assertEquals(ChecksumManifest.Outcome.NOT_LISTED,compare(line("REPORT.TXT")))
        assertEquals(ChecksumManifest.Outcome.NOT_LISTED,compare(line("other.txt")))
        assertEquals(ChecksumManifest.Outcome.INVALID,ChecksumManifest.compare(evidence,entry.copy(),snapshot,line("report.txt")))
        val generated = requireNotNull(ChecksumManifest.generate(evidence,entry,snapshot))
        assertEquals(digest+" *report.txt\n",generated)
        assertEquals(ChecksumManifest.Outcome.MATCH,compare(generated))
        assertNull(ChecksumManifest.generate(evidence,entry.copy(),snapshot))
        val unicode = entry.copy(displayName="rapor-ç.txt")
        val unicodeListing = DirectoryResult.Entries(listOf(unicode),true)
        val unicodeRecord = requireNotNull(ChecksumManifest.generate(evidence,unicode,unicodeListing))
        assertEquals(digest+" *rapor-ç.txt\n",unicodeRecord)
        assertEquals(ChecksumManifest.Outcome.MATCH,ChecksumManifest.compare(evidence,unicode,unicodeListing,unicodeRecord))
        val invalid = entry.copy(displayName="../report.txt")
        assertNull(ChecksumManifest.generate(evidence,invalid,DirectoryResult.Entries(listOf(invalid),true)))
    }

    @Test fun rejectsMalformedOrAmbiguousManifestAsAWholeEvenAfterMatch() {
        val good=line("report.txt")
        for (bad in listOf("",line("../other"),line("/other"),line("folder\\other"),
            line("folder／other"),line("REPORT.TXT"),line("report.txt"),line("report.txt."),
            "g".repeat(64)+"  other.txt",digest+" other.txt",line("other.txt")+"\rX",
            line("other\u202e.txt"),line("other.txt")+"\n\n")) {
            assertEquals("bad row: "+bad,ChecksumManifest.Outcome.INVALID,compare(good+"\n"+bad+"\n"))
        }
        assertEquals(ChecksumManifest.Outcome.INVALID,compare(good+"\r"))
        assertEquals(ChecksumManifest.Outcome.INVALID,compare(good+"\n"+line("other.txt")+"\r"+"x"))
    }

    @Test fun inputAndRowLimitsDoNotSilentlyTruncateOrPreserveValidPaste() {
        val good=line("report.txt")
        val rows=(0 until ChecksumManifest.MAX_ROWS-1).map { line("file$it.txt") }
        assertEquals(ChecksumManifest.Outcome.MATCH,compare((listOf(good)+rows).joinToString("\n")))
        assertEquals(ChecksumManifest.Outcome.INVALID,compare((listOf(good)+rows+line("extra.txt")).joinToString("\n")))
        assertEquals(ChecksumManifest.Outcome.INVALID,compare("x".repeat(ChecksumManifest.MAX_CHARS+1)))
        val marker=requireNotNull(ChecksumManifest.overflowReplacement(good.length,Int.MAX_VALUE))
        assertEquals(ChecksumManifest.Outcome.INVALID,compare(good+marker))
        assertNull(ChecksumManifest.overflowReplacement(0,ChecksumManifest.MAX_CHARS))
    }

    @Test fun manifestFileComparisonReadsOnlyExplicitObservedManifestAndRejectsInvalidInput() {
        val manifest = DirectoryEntry("manifest","checksum.sha256.txt","text/plain",null,null)
        val listing = DirectoryResult.Entries(listOf(entry,manifest),true)
        val valid = line("report.txt")+"\r\n"
        fun run(value: String, row: DirectoryEntry = manifest,
                scope: DirectoryResult.Entries = listing): ChecksumManifest.Outcome =
            ChecksumManifest.compareFile(evidence,entry,row,scope,null,
                { java.io.ByteArrayInputStream(value.toByteArray(Charsets.UTF_8)) })
        assertTrue(ChecksumManifest.importEligible(manifest,entry,listing))
        assertEquals(ChecksumManifest.Outcome.MATCH,run(valid))
        assertEquals(ChecksumManifest.Outcome.MISMATCH,run(line("report.txt","0".repeat(64))))
        assertEquals(ChecksumManifest.Outcome.NOT_LISTED,run(line("other.txt")))
        for (bad in listOf(valid+line("../other"),valid+line("REPORT.TXT"),
            "\uFEFF"+valid,"x".repeat(8193))) assertEquals(ChecksumManifest.Outcome.INVALID,run(bad))
        var opened = false
        fun denied(row: DirectoryEntry, scope: DirectoryResult.Entries) {
            assertEquals(ChecksumManifest.Outcome.INVALID,ChecksumManifest.compareFile(
                evidence,entry,row,scope,null,{ opened=true; error("Unexpected open") }))
            assertFalse(opened)
        }
        denied(manifest.copy(),listing)
        denied(entry,listing)
        denied(manifest,listing.copy(complete=false))
        denied(manifest,listing.copy(entries=listOf(entry,manifest,manifest.copy(documentId="duplicate"))))
        denied(manifest,listing.copy(entries=listOf(entry,manifest,entry.copy(documentId="alias"))))
        for (name in listOf("checksum.sha256","checksum.sha256 (1).txt","CHECKSUM.SHA256.TXT")) {
            val renamed=manifest.copy(displayName=name,mimeType="application/octet-stream")
            assertTrue(ChecksumManifest.importEligible(renamed,entry,listing.copy(entries=listOf(entry,renamed))))
        }
        val wrong=manifest.copy(displayName="checksum.sha256.txt.exe")
        denied(wrong,listing.copy(entries=listOf(entry,wrong)))
        val bytes=valid.toByteArray()
        fun reject(payload: ByteArray, length: Long?, cancelAfterClose: Boolean=false) {
            var closed=false
            try {
                ChecksumManifest.compareFile(evidence,entry,manifest,listing,length,
                    { object : java.io.ByteArrayInputStream(payload) {
                        override fun close() { closed=true; super.close() }
                    } },{ cancelAfterClose && closed })
                fail("Invalid manifest stream accepted")
            } catch (_: java.io.IOException) { }
            assertTrue(closed)
        }
        reject(bytes,bytes.size.toLong()-1)
        reject(bytes+byteArrayOf(0xff.toByte()),null)
        reject(bytes,null,true)
    }

    @Test fun incompleteAmbiguousOrInconsistentObservedScopeNeverMatches() {
        val manifest = line("report.txt")
        for (other in listOf(entry.copy(documentId="other"),
            entry.copy(documentId="other",displayName="REPORT.TXT"),
            entry.copy(documentId="other",displayName="ｒeport.txt"),
            entry.copy(documentId="other",displayName="report.txt."),
            entry.copy(displayName="different.txt"))) {
            assertEquals(ChecksumManifest.Outcome.INVALID,ChecksumManifest.compare(
                evidence,entry,DirectoryResult.Entries(listOf(entry,other),true),manifest))
        }
        assertEquals(ChecksumManifest.Outcome.INVALID,ChecksumManifest.compare(
            evidence,entry,DirectoryResult.Entries(listOf(entry),false),manifest))
        assertNull(ChecksumManifest.generate(evidence,entry,DirectoryResult.Entries(listOf(entry),false)))
        assertNull(ChecksumManifest.generate(evidence,entry,
            DirectoryResult.Entries(listOf(entry,entry.copy(documentId="other",displayName="REPORT.TXT")),true)))
        assertNull(ChecksumManifest.generate(StagedCopyEvidence(4,digest),entry,snapshot))
        assertNull(ChecksumManifest.generate(evidence,entry,DirectoryResult.Entries(listOf(entry,entry),true)))
        assertEquals(ChecksumManifest.Outcome.INVALID,ChecksumManifest.compare(
            StagedCopyEvidence(4,digest),entry,snapshot,manifest))
        val unknown = entry.copy(sizeBytes=null)
        val unknownListing = DirectoryResult.Entries(listOf(unknown),true)
        assertEquals(ChecksumManifest.Outcome.INVALID,ChecksumManifest.compare(
            StagedCopyEvidence(FileChecksum.MAX_BYTES+1,digest),unknown,unknownListing,manifest))
        assertEquals(ChecksumManifest.Outcome.MATCH,ChecksumManifest.compare(
            evidence,unknown,unknownListing,manifest))
        val marker=requireNotNull(ChecksumManifest.overflowReplacement(0,Int.MAX_VALUE))
        assertEquals("\\",marker)
        assertEquals(ChecksumManifest.Outcome.INVALID,compare(marker+manifest))
    }
}
