package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class DocumentComparisonTest {
    @Test fun observedBytesRatherThanDeclaredMetadataDetermineResult() {
        fun compare(a: ByteArray,b: ByteArray) = DocumentComparison.compare(
            { ByteArrayInputStream(a) },{ ByteArrayInputStream(b) })
        assertEquals(DocumentComparison.Result(0,0,true),compare(byteArrayOf(),byteArrayOf()))
        val a = ByteArray(65537) { it.toByte() }
        assertEquals(DocumentComparison.Result(65537,65537,true),compare(a,a.copyOf()))
        val b = a.copyOf().also { it[it.lastIndex] = 12 }
        assertEquals(DocumentComparison.Result(65537,65537,false),compare(a,b))
        assertEquals(DocumentComparison.Result(65537,1,false),compare(a,byteArrayOf(1)))
    }

    @Test fun boundedReadAndCancellationNeverReturnPartialComparison() {
        fun denied(block: () -> Unit) {
            try { block(); fail("Unexpected comparison") } catch (_: IOException) { }
        }
        var remaining = DocumentComparison.MAX_BYTES+1
        var closed = false
        var secondOpened = false
        denied {
            DocumentComparison.compare({
                object : InputStream() {
                    override fun read(): Int = if (remaining-- > 0) 0 else -1
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (remaining <= 0) return -1
                        val n = minOf(remaining,len.toLong()).toInt()
                        b.fill(0,off,off+n)
                        remaining -= n
                        return n
                    }
                    override fun close() { closed = true }
                }
            },{ secondOpened = true; ByteArrayInputStream(byteArrayOf()) })
        }
        assertTrue(closed)
        assertFalse(secondOpened)
        var cancelled = false
        denied {
            DocumentComparison.compare({
                object : ByteArrayInputStream(byteArrayOf(1)) {
                    override fun close() { cancelled = true; super.close() }
                }
            },{ secondOpened = true; ByteArrayInputStream(byteArrayOf()) },{ cancelled })
        }
        assertFalse(secondOpened)
        denied {
            DocumentComparison.compare({ ByteArrayInputStream(byteArrayOf(1)) },{
                object : ByteArrayInputStream(byteArrayOf(1)) {
                    override fun close() { throw IOException("Synthetic close failure") }
                }
            })
        }
    }

    @Test fun completeTextDiffPreservesLineEndingsBomAndOriginalLineNumbers() {
        fun compare(a: String,b: String) = DocumentComparison.compareTextScoped(
            { ByteArrayInputStream(a.toByteArray(Charsets.UTF_8)) },
            { ByteArrayInputStream(b.toByteArray(Charsets.UTF_8)) },{ false }) {}
        val result = compare("\uFEFFsame\r\nold\nlast","same\r\nnew\nlast\n")
        assertFalse(result.matched)
        val diff = requireNotNull(result.difference)
        assertTrue(diff.firstBom)
        assertFalse(diff.secondBom)
        assertEquals(listOf(
            DocumentComparison.ChangedLine(true,2,"old",DocumentComparison.Ending.LF),
            DocumentComparison.ChangedLine(true,3,"last",DocumentComparison.Ending.NONE),
            DocumentComparison.ChangedLine(false,2,"new",DocumentComparison.Ending.LF),
            DocumentComparison.ChangedLine(false,3,"last",DocumentComparison.Ending.LF)),diff.changes)
        assertTrue(compare("Türkçe\r","Türkçe\r").matched)
        assertFalse(compare("a\r","a\n").matched)
        assertFalse(compare("","\n").matched)
        assertFalse(compare("\uFEFF","").matched)
        assertTrue(compare("","").matched)
        val inserted = requireNotNull(compare("a\nb\n","a\nx\nb\n").difference)
        assertEquals(listOf(DocumentComparison.ChangedLine(false,2,"x",DocumentComparison.Ending.LF)),inserted.changes)
        assertEquals(listOf(
            DocumentComparison.AlignedLine(1,1,"a",DocumentComparison.Ending.LF),
            DocumentComparison.AlignedLine(null,2,"x",DocumentComparison.Ending.LF),
            DocumentComparison.AlignedLine(2,3,"b",DocumentComparison.Ending.LF)),inserted.rows)
        val repeated = requireNotNull(compare("a\nx\na\n","a\na\nx\n").difference)
        assertEquals(listOf("a","x","a"),repeated.rows.filter { it.firstNumber != null }.map { it.text })
        assertEquals(listOf("a","a","x"),repeated.rows.filter { it.secondNumber != null }.map { it.text })
        assertEquals(listOf(1,2,3),repeated.rows.mapNotNull { it.firstNumber })
        assertEquals(listOf(1,2,3),repeated.rows.mapNotNull { it.secondNumber })
        assertEquals(emptyList<DocumentComparison.AlignedLine>(),requireNotNull(compare("","").difference).rows)
        val max = "x\n".repeat(DocumentComparison.MAX_DIFF_LINES)
        val maxResult = compare(max,max)
        assertTrue(maxResult.matched)
        assertEquals(DocumentComparison.MAX_DIFF_LINES,requireNotNull(maxResult.difference).rows.size)
        assertEquals(2*DocumentComparison.MAX_DIFF_LINES,requireNotNull(compare(max,"y\n".repeat(DocumentComparison.MAX_DIFF_LINES)).difference).rows.size)
        try { compare(max+"x",""); fail("Too many lines admitted") } catch (_: IOException) { }
        try { compare("x\u0000",""); fail("Binary content admitted") } catch (_: IOException) { }
    }

    @Test fun normalizedTextEqualityIsExplicitAndNeverChangesExactDiff() {
        fun compare(a: String,b: String,normalize: Boolean = true) =
            DocumentComparison.compareTextScoped(
                { ByteArrayInputStream(a.toByteArray(Charsets.UTF_8)) },
                { ByteArrayInputStream(b.toByteArray(Charsets.UTF_8)) },{ false },normalize) {}
        val a = "\uFEFFcafe\u0301\r\nTürkçe\r"
        val b = "café\nTürkçe\n"
        val exact = compare(a,b,false)
        val normalized = compare(a,b)
        assertNull(exact.normalizedMatched)
        assertEquals(true,normalized.normalizedMatched)
        assertFalse(normalized.matched)
        assertEquals(exact.difference,normalized.difference)
        assertEquals(exact.firstBytes,normalized.firstBytes)
        assertEquals(exact.secondBytes,normalized.secondBytes)
        assertEquals(true,compare("","\uFEFF").normalizedMatched)
        assertEquals(true,compare("same","same").normalizedMatched)
        for ((left,right) in listOf("a" to "a\n","" to "\n","a " to "a",
            "A" to "a","\uFB01" to "fi","a\n\n" to "a\n"))
            assertEquals(false,compare(left,right).normalizedMatched)
        val expands = "\u0344".repeat(TextDraftPolicy.MAX_CHARS)
        assertTrue(compare(expands,expands,false).matched)
        try { compare(expands,expands); fail("Normalization expansion admitted") }
        catch (_: IOException) { }
        // The same final pair check protects the optional normalized outcome.
        var checks=0
        try {
            DocumentComparison.compareTextScoped(
                { ByteArrayInputStream(a.toByteArray(Charsets.UTF_8)) },
                { ByteArrayInputStream(b.toByteArray(Charsets.UTF_8)) },{ false },true) {
                if (++checks == 4) throw SecurityException("Synthetic final pair denial")
            }
            fail("Denied normalized comparison returned")
        } catch (_: SecurityException) { }
        assertEquals(4,checks)
    }

    @Test fun textDiffDenialCancellationAndReadFailureNeverReturnPartialResult() {
        for (denyAt in 1..4) {
            var checks = 0
            var opens = 0
            var closes = 0
            fun open(): InputStream {
                opens++
                return object : ByteArrayInputStream("text".toByteArray()) {
                    override fun close() { closes++; super.close() }
                }
            }
            try {
                DocumentComparison.compareTextScoped(::open,::open,{ false }) {
                    if (++checks == denyAt) throw SecurityException("Synthetic pair denial")
                }
                fail("Denied text diff returned")
            } catch (_: SecurityException) { }
            assertEquals(minOf(denyAt-1,2),opens)
            assertEquals(opens,closes)
        }
        var stopped = false
        try {
            DocumentComparison.compareTextScoped({
                object : ByteArrayInputStream("x".toByteArray()) {
                    override fun close() { stopped=true; super.close() }
                }
            },{ error("Must not open second") },{ stopped }) {}
            fail("Cancelled text diff returned")
        } catch (_: IOException) { }
        try {
            DocumentComparison.compareTextScoped({ ByteArrayInputStream("x".toByteArray()) },
                { ByteArrayInputStream(byteArrayOf(0xff.toByte())) },{ false }) {}
            fail("Malformed UTF-8 admitted")
        } catch (_: IOException) { }
    }

    @Test fun explicitUtf16BomComparisonPreservesEncodingAndRawLengths() {
        val content = "Türkçe\r\n😀\n"
        val utf8 = content.toByteArray(Charsets.UTF_8)
        val le = byteArrayOf(0xff.toByte(),0xfe.toByte())+content.toByteArray(Charsets.UTF_16LE)
        val be = byteArrayOf(0xfe.toByte(),0xff.toByte())+content.toByteArray(Charsets.UTF_16BE)
        fun compare(a: ByteArray,b: ByteArray,normalize: Boolean = true) =
            DocumentComparison.compareTextScoped({ ByteArrayInputStream(a) },
                { ByteArrayInputStream(b) },{ false },normalize) {}
        for ((name,bytes) in listOf("UTF-16LE" to le,"UTF-16BE" to be)) {
            val same = compare(bytes,bytes)
            assertTrue(same.matched)
            assertEquals(bytes.size.toLong(),same.firstBytes)
            val other = compare(utf8,bytes)
            assertFalse(other.matched)
            assertEquals(true,other.normalizedMatched)
            assertEquals(utf8.size.toLong(),other.firstBytes)
            assertEquals(bytes.size.toLong(),other.secondBytes)
            val diff = requireNotNull(other.difference)
            assertEquals("UTF-8",diff.firstEncoding)
            assertEquals(name,diff.secondEncoding)
            assertFalse(diff.firstBom)
            assertTrue(diff.secondBom)
            assertTrue(diff.changes.isEmpty())
            assertNull(compare(utf8,bytes,false).normalizedMatched)
            try { TextDraftPolicy.read({ ByteArrayInputStream(bytes) },null); fail("Editor admitted UTF-16") }
            catch (_: IOException) { }
        }
        assertFalse(compare(le,be).matched)
        assertEquals(true,compare(le,be).normalizedMatched)
        assertEquals(true,compare(byteArrayOf(),byteArrayOf(0xff.toByte(),0xfe.toByte())).normalizedMatched)
        val malformed = listOf(le.copyOf(le.size-1),byteArrayOf(0xff.toByte(),0xfe.toByte(),0,0xd8.toByte()),
            byteArrayOf(0xfe.toByte(),0xff.toByte(),0,0),content.toByteArray(Charsets.UTF_16LE),
            byteArrayOf(0xff.toByte(),0xfe.toByte(),0,0),byteArrayOf(0,0,0xfe.toByte(),0xff.toByte()),
            byteArrayOf(0xff.toByte(),0xfe.toByte(),0xff.toByte(),0xfe.toByte()),
            byteArrayOf(0xff.toByte(),0xfe.toByte())+"x".repeat(TextDraftPolicy.MAX_CHARS+1).toByteArray(Charsets.UTF_16LE))
        for (bad in malformed) {
            try { compare(bad,utf8); fail("Invalid or oversized encoded text admitted") }
            catch (_: IOException) { }
        }
    }

    @Test fun bytePositionsCompareCompleteBoundedObservationsWithoutRetainingValues() {
        fun compare(a: ByteArray,b: ByteArray,chunk: Int = 7): DocumentComparison.Result {
            fun stream(bytes: ByteArray) = object : ByteArrayInputStream(bytes) {
                override fun read(b: ByteArray,off: Int,len: Int): Int =
                    super.read(b,off,minOf(len,chunk))
            }
            return DocumentComparison.compareBytePositionsScoped({ stream(a) },{ stream(b) },{ false }) {}
        }
        fun detail(a: ByteArray,b: ByteArray) = requireNotNull(compare(a,b).byteDifference)
        assertEquals(DocumentComparison.ByteDifference(null,0),detail(byteArrayOf(),byteArrayOf()))
        assertEquals(DocumentComparison.ByteDifference(1,2),detail(byteArrayOf(1,2,3),byteArrayOf(1,9,3,4)))
        assertEquals(DocumentComparison.ByteDifference(1,2),detail(byteArrayOf(1,9,3,4),byteArrayOf(1,2,3)))
        assertEquals(DocumentComparison.ByteDifference(0,1),detail(byteArrayOf(),byteArrayOf(1)))
        val max = ByteArray(DocumentComparison.MAX_BYTE_DIFF_BYTES) { it.toByte() }
        val equal = compare(max,max,16384)
        assertTrue(equal.matched)
        assertEquals(max.size.toLong(),equal.firstBytes)
        val changed = max.copyOf().also { it[16384] = 7; it[it.lastIndex] = 0 }
        assertEquals(DocumentComparison.ByteDifference(16384,2),detail(max,changed))
        for (oversizeFirst in listOf(true,false)) {
            val over = ByteArray(max.size+1)
            try {
                if (oversizeFirst) compare(over,max) else compare(max,over)
                fail("Oversized byte comparison admitted")
            } catch (_: IOException) { }
        }
        for (denyAt in 1..3) {
            var checks=0; var opens=0; var closes=0
            fun source(): InputStream {
                opens++
                return object : ByteArrayInputStream(byteArrayOf(1)) {
                    override fun close() { closes++; super.close() }
                }
            }
            try {
                DocumentComparison.compareBytePositionsScoped(::source,::source,{ false }) {
                    if (++checks == denyAt) throw SecurityException("Synthetic denial")
                }
                fail("Denied byte result returned")
            } catch (_: SecurityException) { }
            assertEquals(denyAt-1,opens)
            assertEquals(opens,closes)
        }
        var closed = false
        try {
            DocumentComparison.compareBytePositionsScoped({
                object : ByteArrayInputStream(byteArrayOf(1)) {
                    override fun close() { closed=true; super.close() }
                }
            },{ error("Must not open second") },{ closed }) {}
            fail("Cancelled byte comparison returned")
        } catch (_: IOException) { }
        try {
            DocumentComparison.compareBytePositionsScoped({ ByteArrayInputStream(byteArrayOf(1)) },
                { DocumentComparison.declaredLengthStream(ByteArrayInputStream(byteArrayOf(1)),2) },{ false }) {}
            fail("Truncated second segment admitted")
        } catch (_: IOException) { }
    }

    @Test fun exactRangeComparisonBoundsCoverageAndNeverAcceptsShortEqualPrefixes() {
        val range = DocumentComparison.parseRange("16383","4")!!
        val a = ByteArray(20000) { it.toByte() }
        val b = a.copyOf().also { it[0] = 5; it[19000] = 7 }
        var consumed = 0
        var closed = 0
        fun stream(bytes: ByteArray) = object : ByteArrayInputStream(bytes) {
            override fun skip(n: Long): Long = error("Do not trust skip")
            override fun read(b: ByteArray,off: Int,len: Int): Int =
                super.read(b,off,minOf(len,7)).also { if (it>0) consumed += it }
            override fun close() { closed++ }
        }
        fun compare(left: ByteArray,right: ByteArray) = DocumentComparison.compareRangeScoped(
            range,{ stream(left) },{ stream(right) },{ false }) {}
        val same = compare(a,b)
        assertTrue(same.matched)
        assertEquals(DocumentComparison.RangeDifference(range,DocumentComparison.ByteDifference(null,0)),same.rangeDifference)
        assertEquals(4L,same.firstBytes)
        assertEquals(2*(range.offset+range.length),consumed)
        assertEquals(2,closed)
        b[16384] = 9
        b[16386] = 10
        val different = compare(a,b)
        assertFalse(different.matched)
        assertEquals(DocumentComparison.ByteDifference(16384,2),different.rangeDifference!!.difference)
        for (bad in listOf("" to "1","-1" to "1","0" to "0","1" to "1048577",
            "67108863" to "2","999999999" to "1","０" to "1"," 1" to "1"))
            assertNull(DocumentComparison.parseRange(bad.first,bad.second))
        assertNotNull(DocumentComparison.parseRange("67108863","1"))
        for (short in listOf(0,range.offset,range.offset+range.length-1)) {
            try { compare(a,a.copyOf(short)); fail("Short range admitted") }
            catch (_: IOException) { }
        }
        for (denyAt in 1..3) {
            var checks = 0
            var opens = 0
            fun open(): InputStream { opens++; return ByteArrayInputStream(a) }
            try {
                DocumentComparison.compareRangeScoped(range,::open,::open,{ false }) {
                    if (++checks == denyAt) throw SecurityException("Synthetic denial")
                }
                fail("Denied range returned")
            } catch (_: SecurityException) { }
            assertEquals(denyAt-1,opens)
        }
        var stopped = false
        try {
            DocumentComparison.compareRangeScoped(range,{
                object : ByteArrayInputStream(a) {
                    override fun close() { stopped = true }
                }
            },{ error("Cancelled second range opened") },{ stopped }) {}
            fail("Cancelled range returned")
        } catch (_: IOException) { }
        try {
            DocumentComparison.compareRangeScoped(range,{ ByteArrayInputStream(a) },{
                object : ByteArrayInputStream(b) {
                    override fun close() { throw IOException("Synthetic close failure") }
                }
            },{ false }) {}
            fail("Close failure returned")
        } catch (_: IOException) { }
    }

    @Test fun declaredSegmentLengthNeverAllowsEqualTruncatedPrefixes() {
        for (text in listOf(false,true)) {
            for ((actual,declared) in listOf(2 to 3L,4 to 3L,0 to 1L,1 to 0L,3 to 3L,0 to 0L,3 to null)) {
                var opened = 0
                var closed = 0
                fun source(): InputStream {
                    opened++
                    return DocumentComparison.declaredLengthStream(
                        object : ByteArrayInputStream(ByteArray(actual) { 97 }) {
                            override fun close() { closed++; super.close() }
                        },declared)
                }
                val valid = declared == null || actual.toLong() == declared
                val result = try {
                    if (text) DocumentComparison.compareTextScoped(::source,::source,{ false },true) {}
                    else DocumentComparison.compare(::source,::source)
                } catch (_: IOException) { null }
                assertEquals(valid,result != null)
                if (valid) {
                    assertTrue(requireNotNull(result).matched)
                    assertEquals(actual.toLong(),result.firstBytes)
                    if (text) assertEquals(true,result.normalizedMatched)
                }
                assertEquals(if (valid) 2 else 1,opened)
                assertEquals(opened,closed)
            }
        }
        val single = DocumentComparison.declaredLengthStream(ByteArrayInputStream(byteArrayOf(7)),2)
        single.use {
            assertEquals(7,it.read())
            try { it.read(); fail("Early EOF accepted") } catch (_: IOException) { }
        }
        var closed = false
        val abandoned = DocumentComparison.declaredLengthStream(
            object : ByteArrayInputStream(byteArrayOf(1)) {
                override fun close() { closed=true; super.close() }
            },10)
        abandoned.close()
        assertTrue(closed)
    }

    @Test fun pairAccessMustRemainAdmittedAcrossBothReadsAndClosure() {
        for (denyAt in 1..3) {
            var checks = 0
            var opens = 0
            var closes = 0
            fun open(): InputStream {
                opens++
                return object : ByteArrayInputStream(byteArrayOf(1)) {
                    override fun close() { closes++; super.close() }
                }
            }
            try {
                DocumentComparison.compareScoped(::open,::open,{ false }) {
                    if (++checks == denyAt) throw SecurityException("Synthetic pair denial")
                }
                fail("Denied comparison returned a result")
            } catch (_: SecurityException) { }
            assertEquals(denyAt,checks)
            assertEquals(denyAt-1,opens)
            assertEquals(opens,closes)
        }
        var checks = 0
        val result = DocumentComparison.compareScoped(
            { ByteArrayInputStream(byteArrayOf(1)) },
            { ByteArrayInputStream(byteArrayOf(1)) },{ false }) { checks++ }
        assertTrue(result.matched)
        assertEquals(3,checks)
        // The final authorization callback can itself observe cancellation.
        // No hash result may escape after that last checkpoint.
        var stopped = false
        var finalChecks = 0
        try {
            DocumentComparison.compareScoped(
                { ByteArrayInputStream(byteArrayOf(1)) },
                { ByteArrayInputStream(byteArrayOf(1)) },{ stopped }) {
                if (++finalChecks == 3) stopped = true
            }
            fail("Cancelled final hash comparison returned")
        } catch (_: IOException) { }
        assertEquals(3,finalChecks)
    }
}
