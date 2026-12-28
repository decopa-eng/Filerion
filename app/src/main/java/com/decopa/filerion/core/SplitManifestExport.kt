package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

/** Canonical plan document, not a receipt for exported parts. Names are
 * advisory portable picker suggestions, never provider object locators. */
internal class SplitManifestExport private constructor(
    private val canonical: String, private val payload: ByteArray,
    val evidence: StagedCopyEvidence, private val count: Int
) {
    private val prefix = "filerion-" + evidence.sha256
    val name: String get() = prefix + ".parts"
    fun partName(index: Int): String {
        if (index !in 0 until count) throw IOException("Invalid selected part")
        return prefix + "-part-" + (index+1).toString().padStart(3,'0') + ".bin"
    }
    fun open(): InputStream = ByteArrayInputStream(payload)

    fun requireUnchanged(observed: SplitMerge.Manifest) {
        if (SplitMerge.encode(observed) != canonical) throw IOException("Source plan changed")
    }

    companion object {
        const val MIME = "text/plain"
        fun from(manifest: SplitMerge.Manifest): SplitManifestExport {
            val canonical = SplitMerge.encode(manifest)
            val payload = canonical.toByteArray(Charsets.US_ASCII)
            if (payload.size != canonical.length || payload.size > SplitMerge.MAX_MANIFEST_CHARS)
                throw IOException("Manifest export bound")
            val buffer = ByteArray(SplitMerge.MAX_MANIFEST_CHARS)
            val evidence = try {
                StagedCopy.hashExact({ ByteArrayInputStream(payload) },payload.size.toLong(),buffer,{ false })
            } finally { buffer.fill(0) }
            return SplitManifestExport(canonical,payload,evidence,manifest.parts.size)
        }
    }
}
