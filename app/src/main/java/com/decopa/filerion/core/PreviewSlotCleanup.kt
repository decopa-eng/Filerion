package com.decopa.filerion.core

import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** Only named disposable preview slots. Never walk or erase a directory,
 * follow a link, touch recovery journals or resolve user-controlled paths.
 * The corresponding process-wide workspace owner must hold its lock. */
internal object PreviewSlotCleanup {
    enum class Slot(val directory: String,val file: String) {
        AUDIO("audio-preview-v1","preview.audio"),
        PDF("pdf-preview-v1","preview.pdf"),
        ZIP("zip-preview-v1","preview.zip")
    }

    fun clear(directory: Path,kind: Slot,cancelled: () -> Boolean = { false }): Boolean {
        fun check() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw StagedCopy.Cancelled()
        }
        check()
        if (Files.notExists(directory,NOFOLLOW_LINKS)) return false
        if (!Files.isDirectory(directory,NOFOLLOW_LINKS)) throw IOException("Invalid preview workspace")
        val slot = directory.resolve(kind.file)
        Files.newDirectoryStream(directory).use { entries ->
            for (entry in entries) {
                check()
                if (entry != slot) throw IOException("Unexpected preview workspace entry")
            }
        }
        check()
        if (Files.notExists(slot,NOFOLLOW_LINKS)) return false
        if (!Files.isRegularFile(slot,NOFOLLOW_LINKS)) throw IOException("Invalid preview slot")
        check()
        // Last observation before effect; cancellation cannot retract a completed unlink.
        Files.delete(slot)
        return true
    }
}
