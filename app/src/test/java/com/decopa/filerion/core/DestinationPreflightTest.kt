package com.decopa.filerion.core

import org.junit.Assert.*
import org.junit.Test

class DestinationPreflightTest {
    private val id = DestinationIdentity("test.provider", "root", "folder")
    private val scope = TreeListingIdentity(id.authority,id.rootId,id.folderId,id.rootId)
    private val empty = DirectoryResult.Entries(emptyList(), true,scope)
    private val observation = DestinationObservation(id, true, true, CreationSupport.YES, empty)
    private val contract = DestinationContract(id, ExclusiveCreation.EXACT_NAME_NO_REPLACE, 100)
    private fun evaluate(o: DestinationObservation = observation, c: DestinationContract? = contract,
                         name: String = "file.txt", bytes: Long = 3) =
        DestinationPreflight.evaluate(id, name, bytes, o, c)

    @Test fun qualifiedSyntheticAdapterCanAttemptExactNameOnly() {
        assertEquals(DestinationAdmission.ReadyForExclusiveAttempt(id, "file.txt", 3), evaluate())
    }
    @Test fun advertisedCreationIsNotExclusiveEvidence() {
        assertEquals(DestinationAdmission.Blocked(DestinationBlock.EXCLUSIVE_UNQUALIFIED), evaluate(c = null))
        assertEquals(DestinationAdmission.Blocked(DestinationBlock.EXCLUSIVE_UNQUALIFIED),
            evaluate(c = contract.copy(exclusiveCreation = ExclusiveCreation.UNQUALIFIED)))
    }
    @Test fun independentReadAndWriteGrantsRequired() {
        assertEquals(DestinationAdmission.Blocked(DestinationBlock.READ_DENIED), evaluate(observation.copy(readGranted = false)))
        assertEquals(DestinationAdmission.Blocked(DestinationBlock.WRITE_DENIED), evaluate(observation.copy(writeGranted = false)))
    }
    @Test fun unknownOrUnsupportedCreationFailsClosed() {
        assertEquals(DestinationAdmission.Blocked(DestinationBlock.CREATION_UNKNOWN),
            evaluate(observation.copy(creationSupport = CreationSupport.UNKNOWN)))
        assertEquals(DestinationAdmission.Blocked(DestinationBlock.CREATION_UNSUPPORTED),
            evaluate(observation.copy(creationSupport = CreationSupport.NO)))
    }
    @Test fun changedIdentityRejectsEvenQualifiedContract() {
        for (other in listOf(id.copy(authority = "another.provider"), id.copy(rootId = "other"),
            id.copy(folderId = "other"))) {
            assertEquals(DestinationAdmission.Blocked(DestinationBlock.IDENTITY_CHANGED), evaluate(observation.copy(identity = other)))
            assertEquals(DestinationAdmission.Blocked(DestinationBlock.IDENTITY_CHANGED), evaluate(c = contract.copy(identity = other)))
            val foreign = TreeListingIdentity(other.authority,other.rootId,other.folderId,other.rootId)
            assertEquals(DestinationAdmission.Blocked(DestinationBlock.IDENTITY_CHANGED),
                evaluate(observation.copy(listing = empty.copy(treeIdentity = foreign))))
        }
        assertEquals(DestinationAdmission.Blocked(DestinationBlock.IDENTITY_CHANGED),
            evaluate(observation.copy(listing = empty.copy(treeIdentity = null))))
    }
    @Test fun incompleteListingCannotAuthorizeAttempt() {
        assertEquals(DestinationAdmission.NameBlocked(DestinationNamePlan.IncompleteListing),
            evaluate(observation.copy(listing = empty.copy(complete = false))))
    }
    @Test fun conflictSuggestionIsNotAnAuthorizedNewName() {
        val occupied = DirectoryResult.Entries(listOf(DirectoryEntry("existing", "FILE.TXT", null, null, null)), true,scope)
        assertEquals(DestinationAdmission.NameBlocked(DestinationNamePlan.Conflict("file (1).txt")),
            evaluate(observation.copy(listing = occupied)))
    }
    @Test fun invalidNameFailsBeforeAttempt() {
        assertEquals(DestinationAdmission.NameBlocked(DestinationNamePlan.Invalid(NameRejection.INVALID_CHARACTER)),
            evaluate(name = "../file"))
    }
    @Test fun exactSizeLimitsIncludeEmptyAndRejectOversize() {
        assertEquals(DestinationAdmission.ReadyForExclusiveAttempt(id, "file.txt", 0), evaluate(bytes = 0))
        assertEquals(DestinationAdmission.ReadyForExclusiveAttempt(id, "file.txt", 100), evaluate(bytes = 100))
        assertEquals(DestinationAdmission.Blocked(DestinationBlock.SIZE_EXCEEDS_LIMIT), evaluate(bytes = 101))
    }
    @Test(expected = IllegalArgumentException::class)
    fun negativePayloadNeverAdmitted() { evaluate(bytes = -1) }
}
