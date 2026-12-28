package com.decopa.filerion.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.ImagePreviewPolicy
import com.decopa.filerion.core.PreviewDimensions
import java.io.IOException
import java.nio.ByteBuffer

/** Platform static-image decoder; never opens a second provider stream. */
class SafImageReader(context: Context) {
    private val scoped = SafScopedReader(context)

    fun read(tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): Bitmap {
        if (!ImagePreviewPolicy.eligible(entry, snapshot)) throw IOException("Unsupported image preview")
        // Retain ownership until the scoped reader has revalidated metadata and
        // access after decoding, not merely after reading compressed bytes.
        var owned: Bitmap? = null
        try {
            val result = scoped.read(tree, parentId, entry, snapshot, cancellation) { open, cancelled, observedSize ->
                val bytes = ImagePreviewPolicy.readObserved(open,observedSize,cancelled)
                try {
                    cancellation.throwIfCanceled()
                    var target: PreviewDimensions? = null
                    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                        cancellation.throwIfCanceled()
                        if (info.mimeType != entry.mimeType) throw IOException("Decoded MIME type mismatch")
                        if (info.isAnimated) throw IOException("Animated image preview unsupported")
                        val size = ImagePreviewPolicy.dimensions(info.size.width, info.size.height)
                        target = size
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        decoder.setTargetSize(size.width, size.height)
                        decoder.setOnPartialImageListener { false }
                    }
                    owned = bitmap
                    cancellation.throwIfCanceled()
                    ImagePreviewPolicy.validateDecoded(bitmap.width, bitmap.height, bitmap.allocationByteCount,
                        target ?: throw IOException("Missing decoded dimensions"))
                    bitmap
                } finally { bytes.fill(0) }
            }
            owned = null
            return result
        } finally {
            // Includes rejection by the final scoped check after a successful decode.
            owned?.recycle()
        }
    }
}
