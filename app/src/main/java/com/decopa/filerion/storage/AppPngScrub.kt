package com.decopa.filerion.storage

import android.content.Context
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryEntry
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.ImagePreviewPolicy
import com.decopa.filerion.core.PngScrub
import com.decopa.filerion.core.PrivateCopyStager
import com.decopa.filerion.core.PrivateStageReceipt
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

/** Confirm the original and stripped image have identical decoded sRGB ARGB
 * pixels, one bounded bitmap at a time. Not proof of anonymity or all decoders. */
internal object AppPngScrub {
    fun stage(context: Context,tree: Uri,parentId: String?,entry: DirectoryEntry,
              snapshot: DirectoryResult.Entries,cancellation: CancellationSignal,
              stager: PrivateCopyStager,id: UUID): PrivateStageReceipt {
        if (!PngScrub.eligible(entry,snapshot)) throw IOException("PNG scrub not eligible")
        return stager.stageScoped(id,PngScrub.MAX_BYTES.toLong(),null,{ cancellation.isCanceled }) { consume ->
            SafScopedReader(context).read(tree,parentId,entry,snapshot,cancellation) { open,stopped,size ->
                val input = ImagePreviewPolicy.readObserved(open,size,stopped)
                try {
                    val clean = PngScrub.strip(input,stopped)
                    try {
                        val before = pixels(input,clean.width,clean.height,cancellation)
                        try {
                            val after = pixels(clean.bytes,clean.width,clean.height,cancellation)
                            try {
                                if (!MessageDigest.isEqual(before,after)) throw IOException("PNG rendered pixels changed")
                            } finally { after.fill(0) }
                        } finally { before.fill(0) }
                        cancellation.throwIfCanceled()
                        consume({ ByteArrayInputStream(clean.bytes) },stopped)
                    } finally { clean.bytes.fill(0) }
                } finally { input.fill(0) }
            }
        }
    }
    private fun pixels(bytes: ByteArray,width: Int,height: Int,cancellation: CancellationSignal): ByteArray {
        cancellation.throwIfCanceled()
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder,info,_ ->
            cancellation.throwIfCanceled()
            if (info.mimeType != "image/png" || info.isAnimated || info.size.width != width ||
                info.size.height != height) throw IOException("PNG decoded header mismatch")
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            decoder.setOnPartialImageListener { false }
        }
        try {
            if (bitmap.width != width || bitmap.height != height ||
                bitmap.allocationByteCount.toLong() !in 1L..(PngScrub.MAX_PIXELS*4))
                throw IOException("PNG decode outside bound")
            val digest = MessageDigest.getInstance("SHA-256")
            val row = IntArray(width)
            val packed = ByteArray(width*4)
            try {
                for (y in 0 until height) {
                    cancellation.throwIfCanceled()
                    bitmap.getPixels(row,0,width,0,y,width,1)
                    for (x in row.indices) {
                        val v = row[x]
                        for (b in 0..3) packed[4*x+b] = (v ushr (24-8*b)).toByte()
                    }
                    digest.update(packed)
                }
                cancellation.throwIfCanceled()
                return digest.digest()
            } finally { row.fill(0); packed.fill(0) }
        } finally { bitmap.recycle() }
    }
}
