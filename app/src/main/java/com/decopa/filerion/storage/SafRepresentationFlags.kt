package com.decopa.filerion.storage

import android.database.Cursor
import android.provider.DocumentsContract
import com.decopa.filerion.core.ProviderFlagHints

/** Provider flags are advisory; malformed/missing observations stay unknown. */
internal fun Cursor.observedDocumentFlags(): Long? {
    val index = getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
    if (index < 0 || isNull(index) || getType(index) != Cursor.FIELD_TYPE_INTEGER) return null
    return getLong(index).takeIf { it >= 0 }
}
internal fun Long?.virtualDocumentFlag(): Boolean? =
    this?.let { it and DocumentsContract.Document.FLAG_VIRTUAL_DOCUMENT.toLong() != 0L }

internal fun Cursor.observedVirtualDocument(): Boolean? = observedDocumentFlags().virtualDocumentFlag()

internal fun Long?.providerFlagHints(): ProviderFlagHints {
    fun hint(mask: Int) = ProviderFlagHints.observe(this,mask.toLong())
    return ProviderFlagHints(
        write=hint(DocumentsContract.Document.FLAG_SUPPORTS_WRITE),
        create=hint(DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE),
        rename=hint(DocumentsContract.Document.FLAG_SUPPORTS_RENAME),
        copy=hint(DocumentsContract.Document.FLAG_SUPPORTS_COPY),
        move=hint(DocumentsContract.Document.FLAG_SUPPORTS_MOVE),
        delete=hint(DocumentsContract.Document.FLAG_SUPPORTS_DELETE),
        remove=hint(DocumentsContract.Document.FLAG_SUPPORTS_REMOVE))
}
