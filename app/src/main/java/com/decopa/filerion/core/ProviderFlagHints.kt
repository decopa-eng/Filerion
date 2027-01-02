package com.decopa.filerion.core

/** A document provider flag is only an advisory observation. A flag that
 * is absent is not proof of universal absence; advertised is not qualified
 * support, current permission, version, or atomicity. */
enum class ProviderFlagHint { UNKNOWN, NOT_ADVERTISED, ADVERTISED_UNQUALIFIED }

data class ProviderFlagHints(
    val write: ProviderFlagHint,
    val create: ProviderFlagHint,
    val rename: ProviderFlagHint,
    val copy: ProviderFlagHint,
    val move: ProviderFlagHint,
    val delete: ProviderFlagHint,
    val remove: ProviderFlagHint
) {
    companion object {
        internal fun observe(flags: Long?, mask: Long): ProviderFlagHint {
            require(mask > 0 && (mask and (mask-1)) == 0L)
            return when {
                flags == null || flags < 0 -> ProviderFlagHint.UNKNOWN
                (flags and mask) != 0L -> ProviderFlagHint.ADVERTISED_UNQUALIFIED
                else -> ProviderFlagHint.NOT_ADVERTISED
            }
        }
    }
}
