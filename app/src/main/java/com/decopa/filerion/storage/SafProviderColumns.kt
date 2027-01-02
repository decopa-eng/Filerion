package com.decopa.filerion.storage

import android.database.Cursor
import com.decopa.filerion.core.ProviderColumn

/** Do not allow Cursor.getString/getLong to coerce malformed provider data.
 * Missing and SQL-null fields remain unknown. */
private fun Cursor.columnKind(index: Int): ProviderColumn.Kind =
    if (index < 0) ProviderColumn.Kind.ABSENT else when (getType(index)) {
        Cursor.FIELD_TYPE_NULL -> ProviderColumn.Kind.ABSENT
        Cursor.FIELD_TYPE_STRING -> ProviderColumn.Kind.TEXT
        Cursor.FIELD_TYPE_INTEGER -> ProviderColumn.Kind.INTEGER
        else -> ProviderColumn.Kind.OTHER
    }

internal fun Cursor.strictProviderText(index: Int): String? =
    ProviderColumn.text(columnKind(index)) { getString(index) }

internal fun Cursor.strictProviderInteger(index: Int): Long? =
    ProviderColumn.integer(columnKind(index)) { getLong(index) }
