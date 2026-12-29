package com.decopa.filerion.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.ImagePreviewPolicy
import com.decopa.filerion.core.JpegOrientation
import com.decopa.filerion.core.PreviewDimensions
import java.io.IOException
import java.nio.ByteBuffer

/** Only typed observations of the decoded header and owned encoded bytes. */
internal data class ImageObservation(val bitmap: Bitmap, val encodedBytes: Int,
    val decoderDimensions: PreviewDimensions, val jpegOrientation: Int?)

/** Platform static-image decoder; never opens a second provider stream. */
class SafImageReader(context: Context) {
    private val scoped = SafScopedReader(context)

    fun read(tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): Bitmap =
        readObservation(tree,parentId,entry,snapshot,cancellation).bitmap

    internal fun readObservation(tree: Uri, parentId: String?, entry: DirectoryEntry,
             snapshot: DirectoryResult.Entries, cancellation: CancellationSignal): ImageObservation {
        if (!ImagePreviewPolicy.eligible(entry, snapshot)) throw IOException("Unsupported image preview")
        // Retain ownership until the scoped reader has revalidated metadata and
        // access after decoding, not merely after reading compressed bytes.
        var owned: Bitmap? = null
        try {
            val result = scoped.read(tree, parentId, entry, snapshot, cancellation) { open, cancelled, observedSize ->
                val bytes = ImagePreviewPolicy.readObserved(open,observedSize,cancelled)
                try {
                    cancellation.throwIfCanceled()
                    val orientation = if (entry.mimeType == "image/jpeg") JpegOrientation.read(bytes) else null
                    var reported: PreviewDimensions? = null
                    var target: PreviewDimensions? = null
                    val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                        cancellation.throwIfCanceled()
                        if (info.mimeType != entry.mimeType) throw IOException("Decoded MIME type mismatch")
                        if (info.isAnimated) throw IOException("Animated image preview unsupported")
                        reported = PreviewDimensions(info.size.width,info.size.height)
                        val size = ImagePreviewPolicy.dimensions(info.size.width, info.size.height)
                        target = size
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        decoder.setTargetSize(size.width, size.height)
                        decoder.setOnPartialImageListener { false }
                    }
                    owned = decoded
                    cancellation.throwIfCanceled()
                    val planned = target ?: throw IOException("Missing decoded dimensions")
                    ImagePreviewPolicy.validateDecoded(decoded.width,decoded.height,
                        decoded.allocationByteCount,planned)
                    val transform = orientation?.let {
                        JpegOrientation.displayTransform(it,decoded.width,decoded.height)
                    }
                    val display = if (transform == null || orientation == 1) decoded else {
                        val matrix = Matrix().apply { setValues(transform.values) }
                        val rotated = Bitmap.createBitmap(decoded,0,0,decoded.width,decoded.height,matrix,true)
                        if (rotated !== decoded) decoded.recycle()
                        owned = rotated
                        rotated
                    }
                    val expectedDisplay = transform?.dimensions ?: planned
                    ImagePreviewPolicy.validateDecoded(display.width,display.height,
                        display.allocationByteCount,expectedDisplay)
                    cancellation.throwIfCanceled()
                    ImageObservation(display,bytes.size,reported ?: throw IOException("Missing image header"),orientation)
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
