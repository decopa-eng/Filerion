package com.decopa.filerion.core

import java.io.IOException
import java.nio.file.DirectoryIteratorException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/**
 * Admission bound for new operations in a trusted single-owner private workspace.
 * Counts all retained regular files (including unknown files, journals and failed
 * stages), with conservative room for one new stage, checkpoint and atomic temp.
 * This is logical byte/entry accounting, not a filesystem allocation guarantee.
 */
internal class WorkspaceQuota(private val maxBytes: Long, private val maxEntries: Int) {
    init { require(maxBytes >= 0 && maxEntries in 3..4096) }

    fun admit(directory: Path, payloadBytes: Long) {
        require(payloadBytes >= 0)
        var remaining = maxBytes
        var entries = 0
        fun charge(bytes: Long) {
            if (bytes < 0 || bytes > remaining) throw IOException("Private workspace byte budget exceeded")
            remaining -= bytes
        }
        try {
            Files.newDirectoryStream(directory).use { files ->
                for (path in files) {
                    if (++entries > maxEntries - 3) throw IOException("Private workspace entry budget exceeded")
                    val attrs = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                    if (!attrs.isRegularFile) throw IOException("Unrecognized private workspace entry")
                    charge(attrs.size())
                }
            }
        } catch (e: DirectoryIteratorException) {
            throw IOException("Private workspace enumeration failed", e)
        }
        // The checkpoint format is bounded to 256 bytes; account for both old
        // and temporary records at peak, without overflow in payload + overhead.
        charge(512)
        charge(payloadBytes)
    }
}
