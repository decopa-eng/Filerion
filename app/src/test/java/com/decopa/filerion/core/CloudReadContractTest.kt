package com.decopa.filerion.core

import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class CloudReadContractTest {
    private fun id(n: Long) = UUID(0,n)
    private val binding = CloudReadContract.Binding(id(1),CloudReadContract.Provider.GOOGLE_DRIVE,
        id(2),id(3),CloudReadContract.Extent.EXPLICIT_SELECTION)
    private val identity = CloudReadContract.Identity(binding,id(4),id(5),
        CloudReadContract.Representation.ORIGINAL_BYTES)
    private val bytes = StagedCopyEvidence(7,"a".repeat(64))
    private val observation = CloudReadContract.Observation(identity,id(6),7,
        CloudReadContract.MetadataHash.SHA256)
    private fun row(obs: CloudReadContract.Observation = observation,
                    read: CloudReadContract.VerifiedRead? = null) = CloudReadContract.Row(obs,read)
    private fun snapshot(vararg rows: CloudReadContract.Row,
                         observed: CloudReadContract.Binding = binding, complete: Boolean = true) =
        CloudReadContract.snapshot(binding,observed,1,complete,rows.toList())
    private fun item(result: CloudReadContract.Result) =
        (result as CloudReadContract.Result.Preview).snapshot[id(6)]!!

    @Test fun onlyIndependentOriginalByteEvidenceForExactVersionCanReachSync() {
        assertNull(item(snapshot(row())).content)
        val receipt = CloudReadContract.VerifiedRead(identity,bytes)
        assertEquals(bytes,item(snapshot(row(read=receipt))).content)
        for (kind in CloudReadContract.Representation.entries.filter {
            it != CloudReadContract.Representation.ORIGINAL_BYTES
        }) {
            val other = observation.copy(identity=identity.copy(representation=kind),metadataHash=null)
            assertNull(item(snapshot(row(other))).content)
            assertNull(item(snapshot(row(other))).version)
            assertEquals(CloudReadContract.Result.Blocked(CloudReadContract.Block.REPRESENTATION),
                snapshot(row(other,CloudReadContract.VerifiedRead(other.identity,bytes))))
        }
        for (other in listOf(identity.copy(version=id(9)),identity.copy(objectId=id(9)),
            identity.copy(binding=binding.copy(account=id(9))))) {
            assertEquals(CloudReadContract.Result.Blocked(CloudReadContract.Block.EVIDENCE),
                snapshot(row(read=CloudReadContract.VerifiedRead(other,bytes))))
        }
        assertEquals(CloudReadContract.Result.Blocked(CloudReadContract.Block.EVIDENCE),
            snapshot(row(observation.copy(declaredBytes=8),receipt)))
        val unknown=observation.copy(identity=identity.copy(version=null))
        assertEquals(CloudReadContract.Result.Blocked(CloudReadContract.Block.EVIDENCE),
            snapshot(row(unknown,CloudReadContract.VerifiedRead(unknown.identity,bytes))))
    }

    @Test fun providerMetadataCoverageAndDuplicateIdentityNeverBecomeAuthority() {
        val claims = mapOf(
            CloudReadContract.Provider.GOOGLE_DRIVE to CloudReadContract.MetadataHash.MD5,
            CloudReadContract.Provider.ONEDRIVE to CloudReadContract.MetadataHash.QUICK_XOR,
            CloudReadContract.Provider.DROPBOX to CloudReadContract.MetadataHash.DROPBOX_BLOCK_SHA256,
            CloudReadContract.Provider.NEXTCLOUD to CloudReadContract.MetadataHash.OPAQUE_ETAG,
            CloudReadContract.Provider.S3_COMPATIBLE to CloudReadContract.MetadataHash.COMPOSITE)
        for ((provider,hash) in claims) {
            val b=binding.copy(provider=provider)
            val o=observation.copy(identity=identity.copy(binding=b),metadataHash=hash)
            assertNull(item(CloudReadContract.snapshot(b,b,1,true,listOf(row(o)))).content)
            val wrong=o.copy(metadataHash=if (provider==CloudReadContract.Provider.DROPBOX)
                CloudReadContract.MetadataHash.SHA256 else CloudReadContract.MetadataHash.DROPBOX_BLOCK_SHA256)
            assertEquals(CloudReadContract.Result.Blocked(CloudReadContract.Block.EVIDENCE),
                CloudReadContract.snapshot(b,b,1,true,listOf(row(wrong))))
        }
        for (other in listOf(binding.copy(account=id(9)),binding.copy(collection=id(9)),
            binding.copy(extent=CloudReadContract.Extent.COLLECTION))) {
            assertEquals(CloudReadContract.Result.Blocked(CloudReadContract.Block.SCOPE),
                snapshot(row(),observed=other))
        }
        assertEquals(CloudReadContract.Result.Blocked(CloudReadContract.Block.INCOMPLETE),
            snapshot(row(),complete=false))
        assertEquals(CloudReadContract.Result.Blocked(CloudReadContract.Block.IDENTITY),
            snapshot(row(),row(observation.copy(mapping=id(9)))))
        assertEquals(CloudReadContract.Result.Blocked(CloudReadContract.Block.IDENTITY),
            snapshot(row(),row(observation.copy(identity=identity.copy(objectId=id(9))))))
        assertEquals(CloudReadContract.Result.Blocked(CloudReadContract.Block.SCOPE),
            snapshot(row(observation.copy(identity=identity.copy(binding=binding.copy(account=id(9)))))))
    }
}
