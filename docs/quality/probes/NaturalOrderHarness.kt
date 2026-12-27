package com.decopa.filerion.core

import java.math.BigInteger
import java.text.Collator
import java.util.Locale
import kotlin.random.Random

fun main() {
    var checks = 0
    fun verify(condition: Boolean) { check(condition); checks++ }
    val random = Random(27)
    val order = NaturalNameOrder(Locale.ENGLISH)
    repeat(1000) {
        val a = buildString { repeat(random.nextInt(1, 4097)) { append(random.nextInt(10)) } }
        val b = buildString { repeat(random.nextInt(1, 4097)) { append(random.nextInt(10)) } }
        val value = BigInteger(a).compareTo(BigInteger(b))
        val expected = if (value != 0) value else a.length.compareTo(b.length)
        verify(order.compare(a,b).compareTo(0) == expected.compareTo(0))
    }
    val names = listOf("0","00","1","1a","a","A","a1","a01","a2","a10","a-1","a 1","2a","é2","e2","I","İ","i","ı","ş","s","a\u0301", "á", "🙂2")
    for (locale in listOf(Locale.ENGLISH, Locale.forLanguageTag("tr"))) {
        val comparator = NaturalNameOrder(locale)
        val matrix = names.map { a -> names.map { b -> comparator.compare(a,b).compareTo(0) } }
        for (i in names.indices) for (j in names.indices) {
            verify(matrix[i][j] == -matrix[j][i])
            for (k in names.indices) verify(matrix[i][j] > 0 || matrix[j][k] > 0 || matrix[i][k] <= 0)
        }
        val text = listOf("I","İ","i","ı","ş","s","a\u0301","á")
        val collator = Collator.getInstance(locale)
        for (a in text) for (b in text) verify(comparator.compare(a,b).compareTo(0) == collator.compare(a,b).compareTo(0))
    }
    val prefix = "a1".repeat(2046) + "b"
    val rows = (511 downTo 0).map { prefix + it.toString() }
    verify(rows.maxOf { it.length } == 4096)
    verify(rows.sortedWith(order::compare) == rows.reversed())
    verify(rows.sortedWith { a,b -> order.compare(b,a) } == rows)
    verify(order.compare("file2", "file10") < 0)
    verify(order.compare("0", "00") < 0)
    println("LOCAL_NATURAL_ASSERTIONS $checks passed")
}
