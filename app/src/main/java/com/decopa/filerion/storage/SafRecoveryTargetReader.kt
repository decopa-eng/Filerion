package com.decopa.filerion.storage

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.CancellationSignal
import android.os.Process
import android.provider.DocumentsContract
import com.decopa.filerion.core.ExportPolicy
import com.decopa.filerion.core.MergeSourceExclusion
import com.decopa.filerion.core.PrivateCopyStager
import com.decopa.filerion.core.RecoveryCandidate
import com.decopa.filerion.core.SinglePickerResult
import java.io.IOException

/** Read-only recovery observation from our own live ACTION_OPEN_DOCUMENT
 * result. A matching URI fingerprint is not a physical alias/version proof. */
internal class SafRecoveryTargetReader(private val context: Context) {
    fun resolve(result: Intent): Uri {
        val clip = result.clipData
        val uri = SinglePickerResult.resolve(result.data,clip?.itemCount) { clip?.getItemAt(0)?.uri }
            ?: throw IOException("Missing or ambiguous recovery target")
        val authority = uri.authority ?: throw IOException("Missing recovery target authority")
        if (uri.scheme != "content" || DocumentsContract.isTreeUri(uri) ||
            !DocumentsContract.isDocumentUri(context,uri))
            throw IOException("Unsupported recovery target")
        val id = DocumentsContract.getDocumentId(uri)
        if (id.isBlank() || id.length > 4096 || uri != DocumentsContract.buildDocumentUri(authority,id))
            throw IOException("Noncanonical recovery target")
        if (result.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION == 0 || !granted(uri))
            throw SecurityException("Recovery read grant unavailable")
        return uri
    }

    fun granted(uri: Uri): Boolean = try {
        context.checkUriPermission(uri,Process.myPid(),Process.myUid(),
            Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
    } catch (_: RuntimeException) { false }

    fun review(stager: PrivateCopyStager,candidate: RecoveryCandidate,uri: Uri,
               cancellation: CancellationSignal): Boolean =
        stager.reviewExternalRecovery(candidate,MergeSourceExclusion.fingerprint(uri.toString()),{
            cancellation.throwIfCanceled()
            if (!granted(uri)) throw SecurityException("Recovery read grant unavailable")
            val fd = context.contentResolver.openAssetFileDescriptor(uri,"r",cancellation)
                ?: throw IOException("Missing recovery input")
            fd.observedInputStream(ExportPolicy.MAX_BYTES) { cancellation.isCanceled }
        },{ cancellation.isCanceled }) {
            if (!granted(uri)) throw SecurityException("Recovery read grant unavailable")
        }
}
