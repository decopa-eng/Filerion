package com.decopa.filerion.core

import java.text.Normalizer
import java.util.Locale
import java.util.PriorityQueue

/** Filename-only heuristic. No content reads, equality proof or mutation authority. */
internal object NameSimilarity {
    const val MAX_FILES = 128
    const val MAX_NAME = 128
    const val MAX_PAIRS = 20
    data class PairHint(val first: DirectoryEntry, val second: DirectoryEntry, val percent: Int)
    data class Report(val considered: Int, val excluded: Int, val complete: Boolean,
                      val matchingPairs: Int, val hints: List<PairHint>)
    private data class Name(val entry: DirectoryEntry, val suffix: String, val grams: LongArray)

    private fun name(entry: DirectoryEntry): Name? {
        if (entry.isDirectory || entry.mimeType?.let(ExportPolicy::validMime) != true ||
            entry.displayName.length > MAX_NAME ||
            DisplayLabel.safe(entry.displayName) != entry.displayName) return null
        val value = Normalizer.normalize(entry.displayName, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        if (value.length > MAX_NAME || DisplayLabel.safe(value) != value) return null
        val dot = value.lastIndexOf('.')
        if (dot < 4 || dot == value.lastIndex) return null
        val suffix = value.substring(dot+1)
        if (suffix.length > 16 || suffix.any { it !in 'a'..'z' && it !in '0'..'9' }) return null
        val grams = LongArray(dot-2) { i ->
            (value[i].code.toLong() shl 32) or (value[i+1].code.toLong() shl 16) or value[i+2].code.toLong()
        }
        grams.sort()
        var n = 0
        for (g in grams) if (n == 0 || grams[n-1] != g) grams[n++] = g
        return Name(entry,suffix,grams.copyOf(n))
    }

    private fun score(a: LongArray,b: LongArray): Int {
        var i=0
        var j=0
        var common=0
        while (i<a.size && j<b.size) {
            when {
                a[i]==b[j] -> { common++; i++; j++ }
                a[i]<b[j] -> i++
                else -> j++
            }
        }
        return common*100/(a.size+b.size-common)
    }

    /** Null means invalid snapshot, invalid threshold or too many eligible names.
     * Never silently truncate the candidate population. */
    fun review(listing: DirectoryResult.Entries, threshold: Int): Report? {
        if (threshold !in 60..100 || listing.entries.size > DirectoryListing.MAX_ENTRIES) return null
        val seen = HashSet<String>()
        val names = ArrayList<Name>()
        for (entry in listing.entries) {
            if (!seen.add(entry.documentId)) return null
            val candidate = name(entry) ?: continue
            if (names.size == MAX_FILES) return null
            names.add(candidate)
        }
        names.sortBy { it.entry.documentId }
        val order = compareByDescending<PairHint> { it.percent }
            .thenBy { it.first.documentId }.thenBy { it.second.documentId }
        val top = PriorityQueue<PairHint>(MAX_PAIRS,order.reversed())
        var matches=0
        for (i in names.indices) for (j in i+1 until names.size) {
            val a=names[i]
            val b=names[j]
            if (a.suffix != b.suffix) continue
            val percent=score(a.grams,b.grams)
            if (percent < threshold) continue
            matches++
            val hint=PairHint(a.entry,b.entry,percent)
            if (top.size<MAX_PAIRS) top.add(hint)
            else if (order.compare(hint,requireNotNull(top.peek()))<0) {
                top.remove()
                top.add(hint)
            }
        }
        return Report(names.size,listing.entries.size-names.size,listing.complete,matches,top.sortedWith(order))
    }
}
