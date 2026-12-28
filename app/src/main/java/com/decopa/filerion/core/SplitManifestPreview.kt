package com.decopa.filerion.core

import java.io.IOException
import java.io.InputStream

/** Advisory read-only split plan, never a receipt for materialized parts. */
internal object SplitManifestPreview {
    const val PART_BYTES = 1024L * 1024
    fun eligible(entry: DirectoryEntry, listing: DirectoryResult.Entries): Boolean =
        FileChecksum.eligible(entry,listing) &&
            entry.sizeBytes?.let { it in 0L..SplitMerge.MAX_BYTES } == true

    fun selectedPart(entry: DirectoryEntry, listing: DirectoryResult.Entries,
                     manifest: SplitMerge.Manifest, index: Int): SplitMerge.Part {
        if (!eligible(entry,listing) || manifest.bytes != entry.sizeBytes ||
            manifest.partBytes != PART_BYTES) throw IOException("Unsupported selected part")
        val part = manifest.parts.getOrNull(index) ?: throw IOException("Invalid selected part")
        if (part.index != index || part.bytes !in 0L..PART_BYTES)
            throw IOException("Invalid selected part")
        return part
    }

    fun captureObserved(entry: DirectoryEntry, listing: DirectoryResult.Entries, observedSize: Long?,
                        manifest: SplitMerge.Manifest, index: Int, destination: ByteArray,
                        open: () -> InputStream, cancelled: () -> Boolean) {
        try {
            selectedPart(entry,listing,manifest,index)
            if (entry.sizeBytes != observedSize) throw IOException("Source length changed")
            SplitMerge.capturePart(manifest,index,destination,open,cancelled)
        } catch (failure: Throwable) {
            destination.fill(0)
            throw failure
        }
    }

    fun readObserved(entry: DirectoryEntry, listing: DirectoryResult.Entries, observedSize: Long?,
                     open: () -> InputStream, cancelled: () -> Boolean): SplitMerge.Manifest {
        val size = entry.sizeBytes
        if (!eligible(entry,listing) || size == null || size != observedSize)
            throw IOException("Unsupported split plan")
        return SplitMerge.inspect(size,PART_BYTES,open,cancelled)
    }
}
