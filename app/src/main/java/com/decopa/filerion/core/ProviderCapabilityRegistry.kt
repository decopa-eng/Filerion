package com.decopa.filerion.core

/** Versioned, ephemeral operation evidence. The provider's own version
 * and physical object identity are unknown for generic SAF. A conditional
 * admission is only permission to attempt the existing verified adapter. */
internal object ProviderCapabilityRegistry {
    const val CONTRACT_VERSION = 1
    enum class Operation { RAW_READ, TYPED_EXPORT, WRITE, CREATE, RENAME, COPY, MOVE, DELETE, REMOVE }
    enum class State { SUPPORTED, UNSUPPORTED, UNKNOWN, CONDITIONAL }
    enum class Evidence { ADAPTER_POLICY, PROVIDER_ADVERTISEMENT, NONE }
    data class Assessment(val state: State,val evidence: Evidence,val hint: ProviderFlagHint? = null)

    class Observation internal constructor(private val snapshot: DirectoryResult.Entries,
                                           private val entry: DirectoryEntry) {
        val scope: TreeListingIdentity = requireNotNull(snapshot.treeIdentity)
        val objectId: String = entry.documentId
        val contractVersion: Int = CONTRACT_VERSION
        val providerVersion: String? = null
        private var invalidated = false

        /** Once a scope change or grant loss is observed, this observation
         * cannot be revived by passing an older snapshot or a restored grant.
         * A newly admitted observation is required; no atomic grant lease. */
        @Synchronized
        fun assess(operation: Operation,current: DirectoryResult.Entries,
                   granted: Boolean): Assessment {
            if (current !== snapshot || !granted) invalidated = true
            if (invalidated) return Assessment(State.UNKNOWN,Evidence.NONE)
            return when (operation) {
                Operation.RAW_READ -> Assessment(
                    if (entry.mimeType == null) State.UNKNOWN
                    else if (entry.rawFileCandidate) State.CONDITIONAL else State.UNSUPPORTED,
                    Evidence.ADAPTER_POLICY)
                Operation.TYPED_EXPORT -> Assessment(
                    if (entry.isDirectory || entry.virtualDocument == false) State.UNSUPPORTED
                    else if (entry.mimeType != null && entry.virtualDocument == true) State.CONDITIONAL
                    else State.UNKNOWN,Evidence.ADAPTER_POLICY)
                else -> {
                    val hints = entry.providerHints
                    val hint = when (operation) {
                        Operation.WRITE -> hints?.write
                        Operation.CREATE -> hints?.create
                        Operation.RENAME -> hints?.rename
                        Operation.COPY -> hints?.copy
                        Operation.MOVE -> hints?.move
                        Operation.DELETE -> hints?.delete
                        Operation.REMOVE -> hints?.remove
                        else -> null
                    } ?: ProviderFlagHint.UNKNOWN
                    // Even advertised flags do not establish safe mutation.
                    Assessment(State.UNKNOWN,
                        if (hint == ProviderFlagHint.UNKNOWN) Evidence.NONE
                        else Evidence.PROVIDER_ADVERTISEMENT,hint)
                }
            }
        }
    }

    fun observe(entry: DirectoryEntry,snapshot: DirectoryResult.Entries): Observation? =
        if (snapshot.treeIdentity != null && DirectoryListing.containsUniqueRow(entry,snapshot))
            Observation(snapshot,entry) else null
}
