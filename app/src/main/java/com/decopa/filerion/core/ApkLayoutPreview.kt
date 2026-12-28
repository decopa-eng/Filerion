package com.decopa.filerion.core

import java.io.IOException
import java.util.Locale

/** Restricted archive layout observation, not Android manifest parsing,
 * executable validation, signature verification, trust, or split admission. */
internal data class ApkLayout(val entries: Int, val dexEntries: Int,
    val resourceTable: Boolean, val nativeLibraries: Int, val knownAbis: List<String>,
    val otherAbiLibraries: Int, val legacySignatureFiles: Int)

internal object ApkLayoutPreview {
    private val dex = Regex("classes(?:[2-9]|[1-9][0-9]+)?[.]dex")
    private val known = setOf("armeabi-v7a","arm64-v8a","x86","x86_64","riscv64")
    private val legacy = Regex("META-INF/[^/]+[.](SF|RSA|DSA|EC)")

    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        BinaryPreview.eligible(entry,listing) &&
            (entry.mimeType == "application/vnd.android.package-archive" ||
                entry.displayName.lowercase(Locale.ROOT).endsWith(".apk")) &&
            (entry.sizeBytes == null || entry.sizeBytes in 22L..ZipMetadataIndex.MAX_ARCHIVE)

    /** Caller supplies the already bounded, private-stage ZIP metadata
     * index. No member payload is read and all names remain untrusted. */
    fun inspect(members: List<ZipMember>, cancelled: () -> Boolean = { false }): ApkLayout {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        check()
        if (members.size > ZipMetadataIndex.MAX_ENTRIES) throw IOException("APK entry bound")
        val names = HashSet<String>()
        val abis = sortedSetOf<String>()
        var manifest = false
        var resource = false
        var dexCount = 0
        var nativeCount = 0
        var unknownCount = 0
        var legacyCount = 0
        for (member in members) {
            check()
            if (!names.add(member.name)) throw IOException("Duplicate APK entry")
            if (member.directory) continue
            val name = member.name
            if (name == "AndroidManifest.xml" && member.bytes > 0) manifest = true
            if (name == "resources.arsc" && member.bytes > 0) resource = true
            if (dex.matches(name) && member.bytes > 0) dexCount++
            if (legacy.matches(name) && member.bytes > 0) legacyCount++
            if (name.startsWith("lib/") && name.endsWith(".so") && member.bytes > 0) {
                val parts = name.split('/')
                if (parts.size == 3 && parts[1].isNotEmpty() && parts[2].length > 3) {
                    nativeCount++
                    if (parts[1] in known) abis.add(parts[1]) else unknownCount++
                }
            }
        }
        if (!manifest) throw IOException("Missing APK manifest entry")
        check()
        return ApkLayout(members.size,dexCount,resource,nativeCount,abis.toList(),unknownCount,legacyCount)
    }
}
