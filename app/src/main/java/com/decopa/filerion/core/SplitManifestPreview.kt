package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream

/** Advisory read-only split plan, never a receipt for materialized parts. */
internal object SplitManifestPreview {
    const val PART_BYTES = 1024L * 1024
    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        FileChecksum.eligible(entry,listing) &&
            entry.sizeBytes?.let { it in 0L..SplitMerge.MAX_BYTES } == true

    fun readObserved(entry: DirectoryEntry, listing: DirectoryResult.Entries, observedSize: Long?,
                     open: () -> InputStream, cancelled: () -> Boolean): SplitMerge.Manifest {
        val size = entry.sizeBytes
        if (!eligible(entry,listing) || size == null || size != observedSize)
            throw IOException("Unsupported split plan")
        return SplitMerge.inspect(size,PART_BYTES,open,cancelled)
    }
}
