package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import kotlin.random.Random

fun main() {
    var checks = 0
    fun verify(ok: Boolean) { check(ok); checks++ }
    fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { checks++; return }
        error("Expected IOException")
    }
    val random = Random(27)
    val tokens = listOf("a", "ş", "🙂", "\r", "\n", "\r\n", "\t", "中", " ")
    repeat(1000) {
        val body = buildString { repeat(random.nextInt(256)) { append(tokens.random(random)) } }
        val bom = random.nextBoolean()
        val bytes = ((if (bom) "\uFEFF" else "") + body).toByteArray()
        val draft = TextDraftPolicy.read({ ByteArrayInputStream(bytes) }, bytes.size.toLong())
        verify(draft.original == body && draft.bom == bom)
        val stats = draft.check(body)
        verify(stats.bytes == bytes.size && stats.chars == body.length && !stats.changed)
        verify(stats.lines == Regex("\r\n|\r|\n").findAll(body).count() + 1)
        verify(draft.check(body + "x").changed)
        reject { TextDraftPolicy.read({ ByteArrayInputStream(bytes) }, bytes.size.toLong()+1) }
    }
    val draft = TextDraftPolicy.read({ ByteArrayInputStream(byteArrayOf()) }, 0)
    for (bad in listOf("\u0000", "\u202e", "\u2066", "\u200f", "\uFEFF", "\u2028", "\u061c", "\ud800", "\udc00")) {
        reject { draft.check(bad) }
    }
    verify(draft.check("中".repeat(16384)).bytes == 49152)
    reject { draft.check("a".repeat(16385)) }
    reject { TextDraftPolicy.read({ ByteArrayInputStream(byteArrayOf(0xc3.toByte())) }, null) }
    reject { TextDraftPolicy.read({ error("Must not open") }, 65537) }
    reject { TextDraftPolicy.read({ error("Must not open") }, null) { true } }
    reject { TextDraftPolicy.read({ ByteArrayInputStream(ByteArray(65537) { 65 }) }, null) }
    println("LOCAL_DRAFT_ASSERTIONS $checks passed")
}
