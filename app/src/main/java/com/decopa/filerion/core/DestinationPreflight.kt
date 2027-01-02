package com.decopa.filerion.core

/** Provider IDs are opaque and exact; a name is not an identity. */
data class DestinationIdentity(val authority: String, val rootId: String, val folderId: String) {
    init {
        require(authority.isNotBlank() && authority.length <= 256)
        require(listOf(rootId, folderId).all { it.isNotBlank() && it.length <= 4096 })
    }
}

enum class CreationSupport { YES, NO, UNKNOWN }

/** A provider flag is not proof of an exact-name, exclusive publication primitive. */
enum class ExclusiveCreation { UNQUALIFIED, EXACT_NAME_NO_REPLACE }

data class DestinationObservation(
    val identity: DestinationIdentity,
    val readGranted: Boolean,
    val writeGranted: Boolean,
    val creationSupport: CreationSupport,
    val listing: DirectoryResult.Entries
)

/** Evidence supplied by a trusted, qualified adapter, never by provider flags alone. */
data class DestinationContract(
    val identity: DestinationIdentity,
    val exclusiveCreation: ExclusiveCreation,
    val maxObjectBytes: Long
) {
    init { require(maxObjectBytes >= 0) }
}

enum class DestinationBlock {
    IDENTITY_CHANGED, READ_DENIED, WRITE_DENIED, CREATION_UNSUPPORTED,
    CREATION_UNKNOWN, EXCLUSIVE_UNQUALIFIED, SIZE_EXCEEDS_LIMIT
}

sealed interface DestinationAdmission {
    data class Blocked(val reason: DestinationBlock) : DestinationAdmission
    data class NameBlocked(val plan: DestinationNamePlan) : DestinationAdmission
    /** Only a preflight result. Revalidate and enforce exclusivity at the actual effect. */
    data class ReadyForExclusiveAttempt(val identity: DestinationIdentity, val exactName: String,
                                        val bytes: Long) : DestinationAdmission
}

/** No file effects, URI grants, replacement permission or source removal. */
object DestinationPreflight {
    fun evaluate(expected: DestinationIdentity, requestedName: String, bytes: Long,
                 observed: DestinationObservation, contract: DestinationContract?): DestinationAdmission {
        require(bytes >= 0)
        fun blocked(reason: DestinationBlock) = DestinationAdmission.Blocked(reason)
        // A claimed destination identity cannot make a foreign or unbound
        // directory snapshot evidence for the requested folder.
        if (observed.identity != expected || (contract != null && contract.identity != expected) ||
            !observed.listing.belongsTo(expected.authority,expected.rootId,expected.folderId)) {
            return blocked(DestinationBlock.IDENTITY_CHANGED)
        }
        if (!observed.readGranted) return blocked(DestinationBlock.READ_DENIED)
        if (!observed.writeGranted) return blocked(DestinationBlock.WRITE_DENIED)
        when (observed.creationSupport) {
            CreationSupport.NO -> return blocked(DestinationBlock.CREATION_UNSUPPORTED)
            CreationSupport.UNKNOWN -> return blocked(DestinationBlock.CREATION_UNKNOWN)
            CreationSupport.YES -> Unit
        }
        val name = DestinationNamePolicy.plan(requestedName, observed.listing)
        if (name !is DestinationNamePlan.AvailableInSnapshot) return DestinationAdmission.NameBlocked(name)
        if (contract == null || contract.exclusiveCreation != ExclusiveCreation.EXACT_NAME_NO_REPLACE) {
            return blocked(DestinationBlock.EXCLUSIVE_UNQUALIFIED)
        }
        if (bytes > contract.maxObjectBytes) return blocked(DestinationBlock.SIZE_EXCEEDS_LIMIT)
        return DestinationAdmission.ReadyForExclusiveAttempt(expected, name.exactName, bytes)
    }
}
