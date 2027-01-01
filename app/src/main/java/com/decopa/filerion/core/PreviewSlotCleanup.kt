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

    fun clear(directory: Path,kind: Slot): Boolean {
        if (Files.notExists(directory,NOFOLLOW_LINKS)) return false
        if (!Files.isDirectory(directory,NOFOLLOW_LINKS)) throw IOException("Invalid preview workspace")
        val slot = directory.resolve(kind.file)
        Files.newDirectoryStream(directory).use { entries ->
            for (entry in entries) if (entry != slot)
                throw IOException("Unexpected preview workspace entry")
        }
        if (Files.notExists(slot,NOFOLLOW_LINKS)) return false
        if (!Files.isRegularFile(slot,NOFOLLOW_LINKS)) throw IOException("Invalid preview slot")
        Files.delete(slot)
        return true
    }
}
