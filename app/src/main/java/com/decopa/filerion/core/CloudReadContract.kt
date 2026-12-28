package com.decopa.filerion.core

import java.util.UUID

/** Conservative adapter boundary for offline sync preview only.
 * UUIDs represent local, independently established bindings, not provider
 * credentials, paths, remote identifiers, or actual authorization. */
internal object CloudReadContract {
    enum class Provider { GOOGLE_DRIVE, ONEDRIVE, DROPBOX, NEXTCLOUD, S3_COMPATIBLE }
    enum class Extent { EXPLICIT_SELECTION, COLLECTION }
    enum class Representation { ORIGINAL_BYTES, NATIVE_DOCUMENT, EXPORTED_BYTES, FOLDER, SHORTCUT, UNKNOWN }
    enum class MetadataHash { MD5, SHA1, SHA256, QUICK_XOR, DROPBOX_BLOCK_SHA256, OPAQUE_ETAG, COMPOSITE }

    data class Binding(val scope: UUID, val provider: Provider, val account: UUID,
                       val collection: UUID, val extent: Extent)
    data class Identity(val binding: Binding, val objectId: UUID, val version: UUID?,
                        val representation: Representation)
    /** Provider hash claims are advisory metadata, never SafeCore receipts.
     * Deliberately omit their values from this contract and from the preview. */
    data class Observation(val identity: Identity, val mapping: UUID,
                           val declaredBytes: Long?, val metadataHash: MetadataHash?) {
        init { require(declaredBytes == null || declaredBytes >= 0) }
    }
    /** Only a future trusted adapter may assert independently verified
     * original-byte read and version binding. Construction alone proves
     * neither the remote version nor that a read actually occurred. */
    data class VerifiedRead(val identity: Identity, val evidence: StagedCopyEvidence)
    data class Row(val observation: Observation, val verifiedRead: VerifiedRead? = null)

    enum class Block { SCOPE, INCOMPLETE, LIMIT, IDENTITY, REPRESENTATION, EVIDENCE }
    sealed interface Result {
        data class Blocked(val reason: Block) : Result
        data class Preview(val snapshot: SyncPreview.Snapshot) : Result
    }

    /** Narrow candidate policy, not an exhaustive provider capability list.
     * No provider metadata hash, even SHA256, is promoted to byte evidence. */
    private fun supported(provider: Provider, hash: MetadataHash): Boolean = when (provider) {
        Provider.GOOGLE_DRIVE -> hash in setOf(MetadataHash.MD5,MetadataHash.SHA1,MetadataHash.SHA256)
        Provider.ONEDRIVE -> hash in setOf(MetadataHash.QUICK_XOR,MetadataHash.SHA1,MetadataHash.OPAQUE_ETAG)
        Provider.DROPBOX -> hash == MetadataHash.DROPBOX_BLOCK_SHA256
        Provider.NEXTCLOUD -> hash == MetadataHash.OPAQUE_ETAG
        Provider.S3_COMPATIBLE -> hash in setOf(MetadataHash.OPAQUE_ETAG,MetadataHash.COMPOSITE,MetadataHash.SHA256)
    }

    /** Exact selected-set coverage cannot be promoted to full collection
     * coverage. Unknown or nonoriginal representations stay visible as
     * unknown items, never disappear or acquire content from exports. */
    fun snapshot(binding: Binding, observedBinding: Binding, generation: Long,
                 complete: Boolean, rows: List<Row>): Result {
        if (observedBinding != binding) return Result.Blocked(Block.SCOPE)
        if (!complete) return Result.Blocked(Block.INCOMPLETE)
        if (generation <= 0 || rows.size > SyncPreview.MAX_ITEMS)
            return Result.Blocked(Block.LIMIT)
        val mappings = HashSet<UUID>()
        val objects = HashSet<UUID>()
        val items = ArrayList<SyncPreview.Item>(rows.size)
        for ((observation,read) in rows) {
            val identity = observation.identity
            if (identity.binding != binding) return Result.Blocked(Block.SCOPE)
            if (!mappings.add(observation.mapping) || !objects.add(identity.objectId))
                return Result.Blocked(Block.IDENTITY)
            if (observation.metadataHash?.let { !supported(binding.provider,it) } == true)
                return Result.Blocked(Block.EVIDENCE)
            val original = identity.representation == Representation.ORIGINAL_BYTES
            if (read != null) {
                if (!original) return Result.Blocked(Block.REPRESENTATION)
                if (identity.version == null || read.identity != identity ||
                    observation.declaredBytes?.let { it != read.evidence.bytes } == true)
                    return Result.Blocked(Block.EVIDENCE)
            }
            items.add(SyncPreview.Item(observation.mapping,identity.objectId.toString(),
                if (original) identity.version?.toString() else null,read?.evidence))
        }
        return Result.Preview(SyncPreview.Snapshot(binding.scope,generation,true,items))
    }
}
