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
        val video = row.copy(mimeType="video/mp4")
        assertFalse(AudioPreviewPolicy.eligible(video,DirectoryResult.Entries(listOf(video),true)))
        assertTrue(AudioPreviewPolicy.validTracks(1000,1,1,0))
        assertFalse(AudioPreviewPolicy.validTracks(1000,2,1,1))
        assertFalse(AudioPreviewPolicy.validTracks(1000,2,2,0))
        assertFalse(AudioPreviewPolicy.validTracks(AudioPreviewPolicy.MAX_DURATION_MS+1,1,1,0))
        assertEquals(0,AudioPreviewPolicy.seek(5,12000,false))
        assertEquals(12000,AudioPreviewPolicy.seek(10000,12000,true))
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
