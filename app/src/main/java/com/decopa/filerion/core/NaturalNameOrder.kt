package com.decopa.filerion.core

import java.text.Collator
import java.util.Locale

/** Compare ASCII digit runs by magnitude, and text runs by locale.
 * Keep only sanitized strings as keys, not one object per token.
 * Numeric tokens sort before text; equal magnitudes prefer shorter runs. */
internal class NaturalNameOrder(locale: Locale) {
    private val collator = Collator.getInstance(locale)
    fun key(name: String): String = name

    private fun endOfRun(name: String, start: Int, digit: Boolean): Int {
        var end = start + 1
        while (end < name.length && (name[end] in '0'..'9') == digit) end++
        return end
    }

    private fun number(a: String, startA: Int, endA: Int,
                       b: String, startB: Int, endB: Int): Int {
        var x = startA
        var y = startB
        while (x < endA && a[x] == '0') x++
        while (y < endB && b[y] == '0') y++
        val length = (endA - x).compareTo(endB - y)
        if (length != 0) return length
        while (x < endA) {
            val c = a[x++].compareTo(b[y++])
            if (c != 0) return c
        }
        return (endA - startA).compareTo(endB - startB)
    }

    fun compare(a: String, b: String): Int {
        if (a == b) return 0
        var x = 0
        var y = 0
        while (x < a.length && y < b.length) {
            val digitA = a[x] in '0'..'9'
            val digitB = b[y] in '0'..'9'
            if (digitA != digitB) return if (digitA) -1 else 1
            val endA = endOfRun(a, x, digitA)
            val endB = endOfRun(b, y, digitB)
            val widthA = endA - x
            val widthB = endB - y
            val c = when {
                widthA == widthB && a.regionMatches(x, b, y, widthA) -> 0
                digitA -> number(a, x, endA, b, y, endB)
                else -> collator.compare(a.substring(x, endA), b.substring(y, endB))
            }
            if (c != 0) return c
            x = endA
            y = endB
        }
        return when {
            x < a.length -> 1
            y < b.length -> -1
            else -> 0
        }
    }
}
