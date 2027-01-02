package com.decopa.filerion.storage

import android.database.Cursor
import android.provider.DocumentsContract

/** Only a provider flag observation, not a stable version or write authority.
 * Missing or malformed flags remain unknown; never infer virtual byte access
 * from a display MIME type or logical size. */
internal fun Cursor.observedVirtualDocument(): Boolean? {
    val index = getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
    if (index < 0 || isNull(index)) return null
    val flags = getLong(index)
    if (flags < 0) return null
    return flags and DocumentsContract.Document.FLAG_VIRTUAL_DOCUMENT.toLong() != 0L
}
