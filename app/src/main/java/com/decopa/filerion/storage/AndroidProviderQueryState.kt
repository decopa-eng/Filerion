package com.decopa.filerion.storage

import android.database.Cursor
import android.provider.DocumentsContract
import com.decopa.filerion.core.ProviderQueryState

/** Read the actual extra types, rather than Bundle typed getters silently
 * supplying false/null on a malformed provider response. */
@Suppress("DEPRECATION")
internal fun Cursor.providerQueryState(): ProviderQueryState {
    val observed = extras
    return ProviderQueryState.observe(observed.get(DocumentsContract.EXTRA_LOADING),
        observed.get(DocumentsContract.EXTRA_INFO),observed.get(DocumentsContract.EXTRA_ERROR))
}
