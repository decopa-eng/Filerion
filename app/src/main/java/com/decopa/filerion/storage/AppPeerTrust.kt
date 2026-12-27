package com.decopa.filerion.storage

import android.content.Context
import com.decopa.filerion.core.PeerTrustStore

/** One process-wide owner of the private, non-backed-up trust record. */
internal object AppPeerTrust {
    private var instance: PeerTrustStore? = null
    @Synchronized fun get(context: Context): PeerTrustStore =
        instance ?: PeerTrustStore(context.noBackupFilesDir.toPath().resolve("peer-trust-v1"))
            .also { instance = it }
}
