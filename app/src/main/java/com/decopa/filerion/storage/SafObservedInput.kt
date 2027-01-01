package com.decopa.filerion.storage

import android.os.ParcelFileDescriptor
import android.content.res.AssetFileDescriptor
import com.decopa.filerion.core.DocumentComparison
import java.io.FilterInputStream
import java.io.IOException
import com.decopa.filerion.core.closeWithReportedErrorCheck
import java.io.InputStream

/** A reliable descriptor may report a peer failure separately from EOF.
 * Check available status before close, including prefix reads. No wait for
 * acknowledgement and no guarantee that a later peer error is observed. */
internal fun ParcelFileDescriptor.observedInputStream(): InputStream {
    val descriptor = this
    return object : ParcelFileDescriptor.AutoCloseInputStream(descriptor) {
        private var finished = false
        override fun close() {
            if (finished) return
            finished = true
            closeWithReportedErrorCheck(
                { if (descriptor.canDetectErrors()) descriptor.checkError() },
                { super.close() }
            )
        }
    }
}

/** Own an asset stream while preserving the provider's segment boundaries.
 * The declared length is a consistency limit, not a durable file identity.
 * On a prefix-only read, close checks available peer errors without draining. */
internal fun AssetFileDescriptor.observedInputStream(maxBytes: Long, stopped: () -> Boolean): InputStream {
    try {
        if (stopped()) throw com.decopa.filerion.core.StagedCopy.Cancelled()
        val declared = declaredLength
        if (declared < -1L || declared > maxBytes)
            throw IOException("Unsupported document segment length")
        val pfd = parcelFileDescriptor
        val owned = object : FilterInputStream(createInputStream()) {
            private var closed = false
            override fun close() {
                if (closed) return
                closed = true
                closeWithReportedErrorCheck(
                    { if (pfd.canDetectErrors()) pfd.checkError() },
                    { super.close() })
            }
        }
        return DocumentComparison.declaredLengthStream(owned,declared.takeIf { it >= 0L })
    } catch (failure: Exception) {
        try { close() } catch (cleanup: Exception) {
            if (cleanup !== failure) failure.addSuppressed(cleanup)
        }
        throw failure
    }
}
