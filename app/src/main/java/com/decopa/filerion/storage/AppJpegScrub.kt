package com.decopa.filerion.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.ImagePreviewPolicy
import com.decopa.filerion.core.JpegOrientation
import com.decopa.filerion.core.JpegScrub
import com.decopa.filerion.core.PreviewDimensions
import com.decopa.filerion.core.PrivateCopyStager
import com.decopa.filerion.core.PrivateStageReceipt
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID

/** Reencode only decoded pixels; no original metadata segments, filename
 * payload, thumbnails or appended bytes are transferred. Not anonymization. */
internal object AppJpegScrub {
    fun stage(context: Context,tree: Uri,parentId: String?,entry: DirectoryEntry,
              snapshot: DirectoryResult.Entries,cancellation: CancellationSignal,
              stager: PrivateCopyStager,id: UUID): PrivateStageReceipt {
        if (!JpegScrub.eligible(entry,snapshot)) throw IOException("JPEG scrub not eligible")
        return stager.stageScoped(id,JpegScrub.MAX_ENCODED.toLong(),null,{ cancellation.isCanceled }) { consume ->
            SafScopedReader(context).read(tree,parentId,entry,snapshot,cancellation) { open,stopped,size ->
                val input = ImagePreviewPolicy.readObserved(open,size,stopped)
                var bitmap: Bitmap? = null
                try {
                    val orientation = JpegOrientation.read(input)
                    var planned: PreviewDimensions? = null
                    val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(input))) { decoder,info,_ ->
                        cancellation.throwIfCanceled()
                        if (info.mimeType != "image/jpeg" || info.isAnimated) throw IOException("Unsupported JPEG")
                        val target = ImagePreviewPolicy.dimensions(info.size.width,info.size.height)
                        planned = target
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                        decoder.setTargetSize(target.width,target.height)
                        decoder.setOnPartialImageListener { false }
                    }
                    bitmap = decoded
                    cancellation.throwIfCanceled()
                    ImagePreviewPolicy.validateDecoded(decoded.width,decoded.height,decoded.allocationByteCount,
                        planned ?: throw IOException("Missing JPEG dimensions"),allowQuarterTurnSwap=orientation in 5..8)
                    val output = JpegScrub.EncodingBuffer().use { encoded ->
                        if (!decoded.compress(Bitmap.CompressFormat.JPEG,90,encoded)) throw IOException("JPEG encode failed")
                        encoded.finish(stopped)
                    }
                    try {
                        val width = decoded.width
                        val height = decoded.height
                        decoded.recycle()
                        bitmap = null
                        // Decode the actual stripped output; no partial image or
                        // resizing accepted. Never publish if it cannot be decoded.
                        val checked = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(output))) { decoder,info,_ ->
                            cancellation.throwIfCanceled()
                            if (info.mimeType != "image/jpeg" || info.isAnimated ||
                                info.size.width != width || info.size.height != height) throw IOException("JPEG output mismatch")
                            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                            decoder.setOnPartialImageListener { false }
                        }
                        try {
                            ImagePreviewPolicy.validateDecoded(checked.width,checked.height,checked.allocationByteCount,
                                PreviewDimensions(width,height))
                        } finally { checked.recycle() }
                        cancellation.throwIfCanceled()
                        consume({ ByteArrayInputStream(output) },stopped)
                    } finally { output.fill(0) }
                } finally {
                    bitmap?.recycle()
                    input.fill(0)
                }
            }
        }
    }
}
