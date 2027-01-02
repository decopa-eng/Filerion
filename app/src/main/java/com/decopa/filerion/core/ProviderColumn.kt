package com.decopa.filerion.core

/** Provider fields are typed observations, not coercible display values.
 * Missing/null optional metadata stays unknown; wrong storage types fail
 * closed before any conversion callback is invoked. */
internal object ProviderColumn {
    enum class Kind { ABSENT, TEXT, INTEGER, OTHER }

    fun text(kind: Kind,read: () -> String?): String? = when (kind) {
        Kind.ABSENT -> null
        Kind.TEXT -> requireNotNull(read()) { "Inconsistent provider text" }
        else -> throw IllegalArgumentException("Invalid provider text type")
    }

    fun integer(kind: Kind,read: () -> Long): Long? = when (kind) {
        Kind.ABSENT -> null
        Kind.INTEGER -> read()
        else -> throw IllegalArgumentException("Invalid provider integer type")
    }
}
