package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PeerSnapshotReceiveTest {
    @get:Rule val temp = TemporaryFolder()
    private val abc = StagedCopyEvidence(3,"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    private fun denied(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected peer snapshot rejection")
    }

    @Test fun exactDigestAndLengthBeforeVerified() {
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val id = UUID.randomUUID()
        val receipt = stager.stagePeerSnapshot(id,abc) { consume ->
            consume({ ByteArrayInputStream("abc".toByteArray()) }, { false })
            assertEquals(CopyPhase.STAGING,stager.checkpoint(id)?.progress?.phase)
        }
        assertEquals(abc,receipt.evidence)
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(id)?.progress?.phase)
        assertArrayEquals("abc".toByteArray(),Files.readAllBytes(root.resolve("$id.stage")))
        assertFalse(Files.exists(root.resolve("$id.published")))
    }

    @Test fun sameLengthWrongDigestNeverVerified() {
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val id = UUID.randomUUID()
        denied {
            stager.stagePeerSnapshot(id,abc) { consume ->
                consume({ ByteArrayInputStream("xyz".toByteArray()) }, { false })
            }
        }
        assertEquals(CopyPhase.FAILED,stager.checkpoint(id)?.progress?.phase)
        assertNull(stager.checkpoint(id)?.evidence)
        assertFalse(Files.exists(root.resolve("$id.published")))
    }

    @Test fun shortAndOverlongPayloadsNeverVerified() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        for (payload in listOf("ab","abcd")) {
            val id = UUID.randomUUID()
            denied {
                stager.stagePeerSnapshot(id,abc) { consume ->
                    consume({ ByteArrayInputStream(payload.toByteArray()) }, { false })
                }
            }
            assertEquals(CopyPhase.FAILED,stager.checkpoint(id)?.progress?.phase)
        }
    }

    @Test fun transportFailureAfterValidBodyPreventsVerification() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val id = UUID.randomUUID()
        denied {
            stager.stagePeerSnapshot(id,abc) { consume ->
                consume({ ByteArrayInputStream("abc".toByteArray()) }, { false })
                throw IOException("Fixture transport failed after body")
            }
        }
        assertEquals(CopyPhase.FAILED,stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun cancellationAfterBodyBeforeCommitIsTerminal() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val id = UUID.randomUUID()
        var cancelled = false
        denied {
            stager.stagePeerSnapshot(id,abc,cancelled={cancelled}) { consume ->
                consume({ ByteArrayInputStream("abc".toByteArray()) }, { false })
                cancelled = true
            }
        }
        assertEquals(CopyPhase.CANCELLED,stager.checkpoint(id)?.progress?.phase)
    }

    @Test fun oversizedManifestRejectedBeforeSourceOrJournal() {
        val stager = PrivateCopyStager(temp.newFolder().toPath())
        val id = UUID.randomUUID()
        denied {
            stager.stagePeerSnapshot(id,abc.copy(bytes=PeerReadGrant.MAX_BYTES+1)) {
                fail("Must not open source")
            }
        }
        assertNull(stager.checkpoint(id))
    }

    @Test fun duplicateOperationCannotOverwriteApprovedSnapshot() {
        val root = temp.newFolder().toPath()
        val stager = PrivateCopyStager(root)
        val id = UUID.randomUUID()
        stager.stagePeerSnapshot(id,abc) { consume ->
            consume({ ByteArrayInputStream("abc".toByteArray()) }, { false })
        }
        denied {
            stager.stagePeerSnapshot(id,abc) { fail("Must not reopen source") }
        }
        assertEquals(CopyPhase.VERIFIED,stager.checkpoint(id)?.progress?.phase)
        assertArrayEquals("abc".toByteArray(),Files.readAllBytes(root.resolve("$id.stage")))
    }
}
