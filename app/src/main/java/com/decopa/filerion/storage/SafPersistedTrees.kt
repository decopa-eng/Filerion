package com.decopa.filerion.storage

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.DocumentsContract
import com.decopa.filerion.core.PersistedTreeGrants
import java.io.IOException

/** Read persistence only by explicit picker consent. No stored URI database,
 * no automatic restore and no write grant acquisition. */
internal class SafPersistedTrees(private val context: Context) {
    private val resolver get() = context.contentResolver
    private val read = Intent.FLAG_GRANT_READ_URI_PERMISSION

    private fun canonical(uri: Uri): Boolean = try {
        val authority = uri.authority
        uri.scheme == "content" && !authority.isNullOrBlank() && DocumentsContract.isTreeUri(uri) &&
            DocumentsContract.getTreeDocumentId(uri).let {
                it.isNotBlank() && it.length <= 4096 && uri == DocumentsContract.buildTreeDocumentUri(authority,it)
            }
    } catch (_: RuntimeException) { false }

    fun granted(uri: Uri): Boolean = canonical(uri) &&
        context.checkUriPermission(uri,Process.myPid(),Process.myUid(),read) == PackageManager.PERMISSION_GRANTED

    fun observe(): PersistedTreeGrants.Snapshot<Uri> =
        PersistedTreeGrants.observe(resolver.persistedUriPermissions
            .filter { canonical(it.uri) }
            .map { PersistedTreeGrants.Row(it.uri,it.isReadPermission,it.isWritePermission,it.persistedTime) })

    fun remember(uri: Uri,explicit: Boolean,resultFlags: Int): Boolean {
        if (!PersistedTreeGrants.mayPersist(explicit,resultFlags and read != 0,
                resultFlags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0,granted(uri))) return false
        resolver.takePersistableUriPermission(uri,read)
        return resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission } && granted(uri)
    }

    fun mayOpen(row: PersistedTreeGrants.Row<Uri>): Boolean =
        PersistedTreeGrants.mayOpen(row,observe(),granted(row.root))

    fun forgetRead(row: PersistedTreeGrants.Row<Uri>): Boolean {
        if (!row.read || !PersistedTreeGrants.current(row,observe()))
            throw IOException("Persisted permission changed")
        resolver.releasePersistableUriPermission(row.root,read)
        return resolver.persistedUriPermissions.none { it.uri == row.root && it.isReadPermission }
    }
}
