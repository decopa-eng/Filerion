package com.decopa.filerion.storage

import android.os.ParcelFileDescriptor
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
