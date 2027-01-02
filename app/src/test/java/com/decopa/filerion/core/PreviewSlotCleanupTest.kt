package com.decopa.filerion.core

import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PreviewSlotCleanupTest {
    @get:Rule val temp = TemporaryFolder()
    @Test fun onlyReservedDisposableSlotsAreRemovedAndMissingDirectoriesStayMissing() {
        val root = temp.newFolder().toPath()
        val original = root.resolve("source.txt")
        Files.write(original,byteArrayOf(7))
        val recovery = Files.createDirectory(root.resolve("recovery"))
        Files.write(recovery.resolve("receipt"),byteArrayOf(8))
        for (kind in PreviewSlotCleanup.Slot.entries) {
            val dir = root.resolve(kind.directory)
            assertFalse(PreviewSlotCleanup.clear(dir,kind))
            assertFalse(Files.exists(dir))
            Files.createDirectory(dir)
            val slot = dir.resolve(kind.file)
            Files.write(slot,byteArrayOf(9))
            assertTrue(PreviewSlotCleanup.clear(dir,kind))
            assertFalse(Files.exists(slot))
            assertFalse(PreviewSlotCleanup.clear(dir,kind))
        }
        assertArrayEquals(byteArrayOf(7),Files.readAllBytes(original))
        assertArrayEquals(byteArrayOf(8),Files.readAllBytes(recovery.resolve("receipt")))
    }

    @Test fun cancellationBeforeUnlinkPreservesAllDisposableAndProtectedBytes() {
        val root = temp.newFolder().toPath()
        val protected = Files.write(root.resolve("protected-receipt"),byteArrayOf(8))
        for (kind in PreviewSlotCleanup.Slot.entries) {
            val dir = Files.createDirectory(root.resolve(kind.directory))
            val slot = Files.write(dir.resolve(kind.file),byteArrayOf(7))
            for (stopAt in 1..4) {
                var observations = 0
                try {
                    PreviewSlotCleanup.clear(dir,kind) { ++observations >= stopAt }
                    fail("Cancelled cleanup succeeded")
                } catch (_: StagedCopy.Cancelled) { }
                assertArrayEquals(byteArrayOf(7),Files.readAllBytes(slot))
                assertArrayEquals(byteArrayOf(8),Files.readAllBytes(protected))
            }
            assertTrue(PreviewSlotCleanup.clear(dir,kind))
            assertFalse(Files.exists(slot))
        }
    }

    @Test fun unknownEntriesAndLinksAreNotDeletedOrFollowed() {
        val root = temp.newFolder().toPath()
        val kind = PreviewSlotCleanup.Slot.PDF
        val dir = Files.createDirectory(root.resolve(kind.directory))
        val slot = dir.resolve(kind.file)
        val other = dir.resolve("unrecognized")
        Files.write(slot,byteArrayOf(1))
        Files.write(other,byteArrayOf(2))
        fun reject(path: java.nio.file.Path) {
            try { PreviewSlotCleanup.clear(path,kind); fail("Unexpected cleanup") }
            catch (_: IOException) { }
        }
        reject(dir)
        assertTrue(Files.exists(slot))
        assertTrue(Files.exists(other))
        Files.delete(other)
        Files.delete(slot)
        val target = root.resolve("target")
        Files.write(target,byteArrayOf(3))
        Files.createSymbolicLink(slot,target)
        reject(dir)
        assertTrue(Files.isSymbolicLink(slot))
        assertArrayEquals(byteArrayOf(3),Files.readAllBytes(target))
        val alias = Files.createSymbolicLink(root.resolve("alias"),dir)
        reject(alias)
        assertTrue(Files.isSymbolicLink(alias))
    }
}
