package com.decopa.filerion.core

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

/** Conservative RFC 3659 fact-line parser, not a LIST parser.
 * Accepts one already framed UTF-8 line, without CR/LF. Unknown types never
 * become files/directories. Modification precision and unique fact retained.
 */
internal object FtpsMachineFacts {
    const val MAX_LINE_BYTES = 16384
    enum class Kind { FILE, DIRECTORY, CURRENT, PARENT, OTHER }
    data class Attributes(val kind: Kind,val bytes: Long?,val modified: String?,val unique: String?)
    data class Row(val name: String,val attributes: Attributes) {
        override fun toString()="FtpsMachineFacts.Row(redacted)"
    }

    private val stamp=DateTimeFormatter.ofPattern("uuuuMMddHHmmss",Locale.ROOT)
        .withResolverStyle(ResolverStyle.STRICT)
    private val timePattern=Regex("[0-9]{14}(\\.[0-9]{1,9})?")
    private val keyPattern=Regex("[A-Za-z0-9.-]{1,64}")
    private val sizePattern=Regex("0|[1-9][0-9]{0,18}")

    fun parse(line: String): Row? {
        if (line.length !in 1..MAX_LINE_BYTES || line.toByteArray(Charsets.UTF_8).size>MAX_LINE_BYTES ||
            line.any { Character.isISOControl(it) } ||
            !Charsets.UTF_8.newEncoder().canEncode(line)) return null
        val separator=line.indexOf(' ')
        if (separator !in 2 until line.lastIndex || line[separator-1]!=';') return null
        val name=line.substring(separator+1)
        val fields=line.substring(0,separator-1).split(';')
        if (fields.size !in 1..32) return null
        val facts=HashMap<String,String>()
        for (field in fields) {
            val equals=field.indexOf('=')
            if (equals<=0) return null
            val key=field.substring(0,equals)
            val value=field.substring(equals+1)
            if (!keyPattern.matches(key) || value.length !in 1..256 ||
                value.any { it.code !in 33..126 } ||
                facts.put(key.lowercase(Locale.ROOT),value)!=null) return null
        }
        val type=facts["type"] ?: return null
        val kind=when(type.lowercase(Locale.ROOT)) {
            "file" -> Kind.FILE
            "dir" -> Kind.DIRECTORY
            "cdir" -> Kind.CURRENT
            "pdir" -> Kind.PARENT
            else -> Kind.OTHER
        }
        val bytes=facts["size"]?.let {
            if (!sizePattern.matches(it)) return null
            it.toLongOrNull() ?: return null
        }
        val modified=facts["modify"]?.let {
            if (!timePattern.matches(it)) return null
            try { LocalDateTime.parse(it.substring(0,14),stamp) }
            catch (_: java.time.DateTimeException) { return null }
            it
        }
        return Row(name,Attributes(kind,bytes,modified,facts["unique"]))
    }
}
