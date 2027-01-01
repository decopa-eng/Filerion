package com.decopa.filerion.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AudioPreviewPolicyTest {
    @get:Rule val temp = TemporaryFolder()
    private fun reject(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        fail("Expected IOException")
    }
    @Test fun exactAudioRowAndPlaybackBounds() {
        val row = DirectoryEntry("id","song.mp3","audio/mpeg",42,null)
        val listing = DirectoryResult.Entries(listOf(row),true)
        assertTrue(AudioPreviewPolicy.eligible(row,listing))
        assertFalse(AudioPreviewPolicy.eligible(row.copy(),listing))
        val largest = row.copy(sizeBytes=AudioPreviewPolicy.MAX_BYTES)
        assertTrue(AudioPreviewPolicy.eligible(largest,DirectoryResult.Entries(listOf(largest),true)))
        val tooLarge = largest.copy(sizeBytes=AudioPreviewPolicy.MAX_BYTES+1)
        assertFalse(AudioPreviewPolicy.eligible(tooLarge,DirectoryResult.Entries(listOf(tooLarge),true)))
        assertFalse(AudioPreviewPolicy.eligible(largest,DirectoryResult.Entries(listOf(largest,largest),true)))
        val video = row.copy(mimeType="video/mp4")
        assertFalse(AudioPreviewPolicy.eligible(video,DirectoryResult.Entries(listOf(video),true)))
        // Unknown extractor duration still requires a valid prepared duration.
        val limit = AudioPreviewPolicy.MAX_DURATION_MS.toLong()*1000L
        for (duration in listOf(null,-1L,0L,1L,limit))
            assertTrue(AudioPreviewPolicy.validAudioPreflight(1,1,0,duration))
        for (duration in listOf(-2L,limit+1,Long.MAX_VALUE))
            assertFalse(AudioPreviewPolicy.validAudioPreflight(1,1,0,duration))
        assertFalse(AudioPreviewPolicy.validAudioPreflight(0,1,0,null))
        assertFalse(AudioPreviewPolicy.validAudioPreflight(17,1,0,null))
        assertFalse(AudioPreviewPolicy.validAudioPreflight(1,0,0,null))
        assertFalse(AudioPreviewPolicy.validAudioPreflight(2,2,0,1000L))
        assertFalse(AudioPreviewPolicy.validAudioPreflight(2,1,1,1000L))
        assertFalse(AudioPreviewPolicy.validTracks(0,1,1,0))
        assertTrue(AudioPreviewPolicy.validTracks(1000,1,1,0))
        assertFalse(AudioPreviewPolicy.validTracks(1000,2,1,1))
        assertFalse(AudioPreviewPolicy.validTracks(1000,2,2,0))
        assertFalse(AudioPreviewPolicy.validTracks(AudioPreviewPolicy.MAX_DURATION_MS+1,1,1,0))
        assertEquals(0,AudioPreviewPolicy.seek(5,12000,false))
        assertEquals(12000,AudioPreviewPolicy.seek(10000,12000,true))
    }
    @Test fun videoRequiresExactRowAndBoundedSingleVideoTrack() {
        val row = DirectoryEntry("id","clip.mp4","video/mp4",AudioPreviewPolicy.MAX_VIDEO_BYTES,null)
        val listing = DirectoryResult.Entries(listOf(row),true)
        assertTrue(AudioPreviewPolicy.videoEligible(row,listing))
        assertFalse(AudioPreviewPolicy.videoEligible(row.copy(),listing))
        val big = row.copy(sizeBytes=AudioPreviewPolicy.MAX_VIDEO_BYTES+1)
        assertFalse(AudioPreviewPolicy.videoEligible(big,DirectoryResult.Entries(listOf(big),true)))
        assertTrue(AudioPreviewPolicy.validVideoTracks(1000,2,1,1,1920,1080))
        assertTrue(AudioPreviewPolicy.validVideoTracks(1000,1,0,1,1080,1920))
        assertFalse(AudioPreviewPolicy.validVideoTracks(1000,1,1,1,1920,1080))
        assertFalse(AudioPreviewPolicy.validVideoTracks(1000,2,0,2,1920,1080))
        assertFalse(AudioPreviewPolicy.validVideoTracks(1000,1,0,1,1920,1920))
        assertFalse(AudioPreviewPolicy.validVideoSize(0,1080))
        assertFalse(AudioPreviewPolicy.validVideoSize(3840,2160))
        val workspace = AudioPreviewWorkspace(temp.newFolder().toPath())
        reject { workspace.open({ error("Must not open") },AudioPreviewPolicy.MAX_BYTES+1,{ false }) {
            Files.newInputStream(it)
        } }
    }
    @Test fun preparationRequiresLiveVideoSurfaceAndCannotRestartAfterClose() {
        val sourceFirst = MediaPreparationGate(true)
        sourceFirst.sourceAttached()
        assertFalse(sourceFirst.takeStart())
        sourceFirst.surfaceAvailable(true)
        assertTrue(sourceFirst.takeStart())
        sourceFirst.surfaceAvailable(false)
        sourceFirst.surfaceAvailable(true)
        assertFalse(sourceFirst.takeStart())
        val surfaceFirst = MediaPreparationGate(true)
        surfaceFirst.surfaceAvailable(true)
        assertFalse(surfaceFirst.takeStart())
        surfaceFirst.surfaceAvailable(false)
        surfaceFirst.sourceAttached()
        assertFalse(surfaceFirst.takeStart())
        surfaceFirst.close()
        surfaceFirst.surfaceAvailable(true)
        assertFalse(surfaceFirst.surfaceReady)
        assertFalse(surfaceFirst.takeStart())
        val audio = MediaPreparationGate(false)
        audio.sourceAttached()
        assertTrue(audio.takeStart())
        assertFalse(audio.takeStart())
    }
    @Test fun onlyVerifiedHandleEscapesAndFailuresCleanSlot() {
        val root = temp.newFolder().toPath()
        val workspace = AudioPreviewWorkspace(root)
        val data = byteArrayOf(1,2,3)
        workspace.open({ ByteArrayInputStream(data) },3,{ false }) { Files.newInputStream(it) }.use {
            assertArrayEquals(data,it.readBytes())
            assertFalse(Files.exists(root.resolve("preview.audio")))
        }
        reject { workspace.open({ ByteArrayInputStream(data) },4,{ false }) { Files.newInputStream(it) } }
        assertFalse(Files.exists(root.resolve("preview.audio")))
        var stopped = false
        var released = false
        reject {
            workspace.open({ ByteArrayInputStream(data) },3,{ stopped }) {
                stopped = true
                java.io.Closeable { released = true }
            }
        }
        assertTrue(released)
        assertFalse(Files.exists(root.resolve("preview.audio")))
    }
}
