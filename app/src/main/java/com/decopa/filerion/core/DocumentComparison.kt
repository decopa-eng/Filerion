package com.decopa.filerion.core

import java.io.InputStream

/** Two explicitly selected streams, observed sequentially. Equality means
 * the observed lengths and SHA-256 digests matched, not stable file identity,
 * a common version, provider authorization, or a sync mutation decision. */
internal object DocumentComparison {
    const val MAX_BYTES = ExportPolicy.MAX_BYTES
    const val MAX_DIFF_LINES = 128
    enum class Ending { NONE, LF, CRLF, CR }
    data class ChangedLine(val removed: Boolean, val number: Int, val text: String, val ending: Ending)
    data class AlignedLine(val firstNumber: Int?, val secondNumber: Int?, val text: String, val ending: Ending)
    data class TextDifference(val firstBom: Boolean, val secondBom: Boolean, val rows: List<AlignedLine>,
                              val firstEncoding: String = "UTF-8", val secondEncoding: String = "UTF-8") {
        val changes: List<ChangedLine> get() = rows.mapNotNull { row ->
            when {
                row.secondNumber == null -> ChangedLine(true,requireNotNull(row.firstNumber),row.text,row.ending)
                row.firstNumber == null -> ChangedLine(false,row.secondNumber,row.text,row.ending)
                else -> null
            }
        }
    }
    data class Result(val firstBytes: Long, val secondBytes: Long, val matched: Boolean,
                      val difference: TextDifference? = null, val normalizedMatched: Boolean? = null)

    /** Explicit canonical comparison only: ignore a leading encoding BOM
     * (already separated by TextDraftPolicy), map CRLF/CR to LF and NFC.
     * Preserve case, spaces, final line termination and compatibility forms. */
    private fun canonicalText(text: String): String {
        val canonical = java.text.Normalizer.normalize(
            text.replace("\r\n","\n").replace('\r','\n'),java.text.Normalizer.Form.NFC)
        if (canonical.length > TextDraftPolicy.MAX_CHARS)
            throw java.io.IOException("Normalized text limit")
        return canonical
    }

    /** Guard a provider-declared asset segment length. EOF before that
     * length (or excess exposed bytes) is an error, not an equal prefix.
     * Closing an abandoned read still closes the owned stream without
     * attempting to consume the rest. Unknown length uses ordinary EOF.
     * This cannot prove the physical backing object or a stable version. */
    fun declaredLengthStream(input: InputStream, expectedBytes: Long?): InputStream {
        if (expectedBytes == null) return input
        require(expectedBytes >= 0)
        return object : InputStream() {
            private var observed = 0L
            private fun account(count: Int) {
                if (count == -1) {
                    if (observed != expectedBytes)
                        throw java.io.IOException("Incomplete declared document segment")
                } else {
                    if (count < 0 || count.toLong() > expectedBytes-observed)
                        throw java.io.IOException("Document segment length mismatch")
                    observed += count
                }
            }
            override fun read(): Int {
                val value = input.read()
                if (value !in -1..255) throw java.io.IOException("Invalid document byte")
                account(if (value == -1) -1 else 1)
                return value
            }
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                if (offset < 0 || length < 0 || offset > bytes.size-length)
                    throw IndexOutOfBoundsException()
                if (length == 0) return 0
                val count = input.read(bytes,offset,length)
                if (count > length) throw java.io.IOException("Invalid document read count")
                account(count)
                return count
            }
            override fun close() = input.close()
        }
    }

    private data class Line(val text: String, val ending: Ending)

    /** Preserve the actual line ending and distinguish empty files from
     * empty terminated lines. No whitespace or Unicode normalization. */
    private fun lines(text: String): List<Line> {
        val result = ArrayList<Line>()
        var start = 0
        var at = 0
        while (at < text.length) {
            val ch = text[at]
            if (ch == '\r' || ch == '\n') {
                val ending = if (ch == '\n') Ending.LF
                    else if (at+1 < text.length && text[at+1] == '\n') Ending.CRLF else Ending.CR
                if (result.size == MAX_DIFF_LINES) throw java.io.IOException("Text diff line limit")
                result.add(Line(text.substring(start,at),ending))
                at += if (ending == Ending.CRLF) 2 else 1
                start = at
            } else at++
        }
        if (start < text.length) {
            if (result.size == MAX_DIFF_LINES) throw java.io.IOException("Text diff line limit")
            result.add(Line(text.substring(start),Ending.NONE))
        }
        return result
    }

    /** Explicit small-text mode; complete UTF-8 or BOM-marked UTF-16 and
     * their original BOM/line endings are compared, not sanitized previews.
     * LCS is bounded to 129 x 129 cells; no patch or write authority. */
    fun compareTextScoped(first: () -> InputStream, second: () -> InputStream,
                          cancelled: () -> Boolean, normalize: Boolean = false,
                          checkAccess: () -> Unit): Result {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        check()
        checkAccess()
        val firstText = TextDraftPolicy.readForComparison(first,cancelled)
        val a = firstText.draft
        val left = lines(a.original)
        check()
        checkAccess()
        val secondText = TextDraftPolicy.readForComparison(second,cancelled)
        val b = secondText.draft
        val right = lines(b.original)
        check()
        checkAccess()
        val lcs = Array(left.size+1) { IntArray(right.size+1) }
        for (i in left.indices.reversed()) {
            check()
            for (j in right.indices.reversed()) {
                lcs[i][j] = if (left[i] == right[j]) 1+lcs[i+1][j+1]
                    else maxOf(lcs[i+1][j],lcs[i][j+1])
            }
        }
        val rows = ArrayList<AlignedLine>(left.size+right.size)
        var i = 0
        var j = 0
        while (i < left.size || j < right.size) {
            check()
            if (i < left.size && j < right.size && left[i] == right[j]) {
                val line = left[i]
                rows.add(AlignedLine(i+1,j+1,line.text,line.ending))
                i++; j++
            } else if (i < left.size && (j == right.size || lcs[i+1][j] >= lcs[i][j+1])) {
                val line = left[i]
                rows.add(AlignedLine(i+1,null,line.text,line.ending))
                i++
            } else {
                val line = right[j]
                rows.add(AlignedLine(null,j+1,line.text,line.ending))
                j++
            }
        }
        val difference = TextDifference(a.bom,b.bom,java.util.Collections.unmodifiableList(rows),
            firstText.encoding,secondText.encoding)
        val normalized = if (normalize) {
            check()
            val leftCanonical = canonicalText(a.original)
            check()
            val rightCanonical = canonicalText(b.original)
            check()
            leftCanonical == rightCanonical
        } else null
        val result = Result(firstText.bytes.toLong(),secondText.bytes.toLong(),
            rows.all { it.firstNumber != null && it.secondNumber != null } &&
                a.bom == b.bom && firstText.encoding == secondText.encoding,
            difference,normalized)
        check()
        checkAccess()
        check()
        return result
    }

    fun compare(first: () -> InputStream, second: () -> InputStream,
                cancelled: () -> Boolean = { false }): Result =
        compareScoped(first,second,cancelled) {}

    /** Caller supplies the current authorization check for both selected
     * documents. Check before either read and again after both stream closes.
     * A point-in-time check is not an atomic provider version or grant lease. */
    fun compareScoped(first: () -> InputStream, second: () -> InputStream,
                      cancelled: () -> Boolean, checkAccess: () -> Unit): Result {
        val buffer = ByteArray(64 * 1024)
        try {
            checkAccess()
            val a = StagedCopy.hashBounded(first,MAX_BYTES,buffer,cancelled)
            buffer.fill(0)
            checkAccess()
            val b = StagedCopy.hashBounded(second,MAX_BYTES,buffer,cancelled)
            checkAccess()
            return Result(a.bytes,b.bytes,a == b)
        } finally { buffer.fill(0) }
    }
}
