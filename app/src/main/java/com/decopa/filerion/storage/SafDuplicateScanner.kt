package com.decopa.filerion.storage

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import android.net.Uri
import android.os.CancellationSignal
import com.decopa.filerion.core.DirectoryResult
import com.decopa.filerion.core.DuplicateReport
import com.decopa.filerion.core.DuplicateScan
import com.decopa.filerion.core.StagedCopy

/** All reads remain within the observed folder and the existing transient read grant. */
internal class SafDuplicateScanner(private val context: Context) {
    private val scoped = SafScopedReader(context)
    fun scan(tree: Uri, parentId: String?, snapshot: DirectoryResult.Entries,
             cancellation: CancellationSignal): DuplicateReport {
        fun checkGrant() {
            cancellation.throwIfCanceled()
            if (context.checkUriPermission(tree,Process.myPid(),Process.myUid(),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION) != PackageManager.PERMISSION_GRANTED)
                throw SecurityException("Scan scope denied")
        }
        checkGrant()
        val report = DuplicateScan.scan(snapshot, { cancellation.isCanceled }) { entry, buffer ->
            checkGrant()
            scoped.read(tree, parentId, entry, snapshot, cancellation) { source, cancelled, observedSize ->
                StagedCopy.hashExact(source, requireNotNull(observedSize), buffer, cancelled)
            }
        }
        checkGrant()
        return report
    }
}
