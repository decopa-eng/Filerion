package com.decopa.filerion.core

/** Single-member extraction, not filesystem path reconstruction. */
internal object ZipExtractionPolicy {
    const val MAX_MEMBER_BYTES = 32L * 1024 * 1024
    fun name(member: ZipMember): String = member.name.substringAfterLast('/')
    fun eligible(member: ZipMember): Boolean =
        !member.directory && member.bytes in 0..MAX_MEMBER_BYTES &&
            member.compressedBytes in 0..ZipMetadataIndex.MAX_ARCHIVE &&
            member.crc32 in 0..0xffffffffL && member.method in setOf(0,8) &&
            DestinationNamePolicy.rejection(name(member)) == null
}
