package com.decopa.filerion.core

import java.io.InputStream
import java.io.OutputStream

/**
 * Internal trusted adapter for a document created by an explicit user action.
 * Not an arbitrary existing target. All methods refer to the same exact object.
 * The fingerprint binds opaque target identity, not the display name.
 * No general provider isolation, power-loss durability or deletion authority.
 */
internal interface NewDocumentTarget {
    val fingerprint: String
    fun checkEmpty()
    fun openOutput(): OutputStream
    fun openRead(): InputStream
    fun checkAfter(expectedBytes: Long)
}

data class NewDocumentReceipt(val operationId: java.util.UUID, val evidence: StagedCopyEvidence,
                              val targetSha256: String)
