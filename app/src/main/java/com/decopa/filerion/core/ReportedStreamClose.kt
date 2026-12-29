package com.decopa.filerion.core

/** Check an already reported transport failure before releasing the owned
 * stream. A successful check is not an acknowledgement or durability proof.
 * Preserve the primary error and always attempt closure, including on failure. */
internal fun closeWithReportedErrorCheck(check: () -> Unit, close: () -> Unit) {
    try {
        check()
    } catch (failure: Throwable) {
        try { close() }
        catch (cleanup: Throwable) {
            if (cleanup !== failure) failure.addSuppressed(cleanup)
        }
        throw failure
    }
    close()
}
