package com.decopa.filerion.core

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.util.Base64
import java.util.UUID

/**
 * Candidate app-local profile catalog in a dedicated no-backup workspace.
 * One process-wide trusted owner; directory must be under app-private storage.
 * Labels are not identities. No implicit migration, deletion, active profile
 * restoration or platform grant association. Paths are storage locations only,
 * not access authority. Production consumers must independently enforce the
 * current profile/session, grant, source version and operation at use.
 */
internal class ProfileCatalog(private val directory: Path) {
    data class Profile(val id: UUID,val label: String)
    data class Snapshot(val revision: Long,val profiles: List<Profile>)
    enum class Partition(val leaf: String) {
        DERIVATIVES("derivatives"), VAULT("vault"), RECOVERY("recovery"), GRANTS("grants")
    }

    private val file get() = directory.resolve("catalog.v1")
    private fun reject(): Nothing = throw IOException("Profile catalog unavailable")
    private fun validLabel(label: String): Boolean =
        label.isNotBlank() && label.length <= 80 && label.none { it.isISOControl() } &&
            label.toByteArray(Charsets.UTF_8).toString(Charsets.UTF_8) == label
    private fun encode(snapshot: Snapshot): ByteArray {
        if (snapshot.revision != snapshot.profiles.size.toLong() ||
            snapshot.profiles.size !in 1..WorkspaceAccessBroker.MAX_PROFILES ||
            snapshot.profiles.map { it.id }.toSet().size != snapshot.profiles.size ||
            snapshot.profiles.any { !validLabel(it.label) }) reject()
        val rows = snapshot.profiles.joinToString("\n") {
            "${it.id}|${Base64.getUrlEncoder().withoutPadding().encodeToString(it.label.toByteArray(Charsets.UTF_8))}"
        }
        val body = "1|${snapshot.revision}\n$rows"
        return (body+"\n"+MergeSourceExclusion.fingerprint(body)).toByteArray(Charsets.UTF_8)
            .also { if (it.size > MAX_BYTES) reject() }
    }

    private fun readBounded(path: Path,limit: Int): ByteArray {
        if (!Files.isRegularFile(path,NOFOLLOW_LINKS)) reject()
        val buffer = ByteBuffer.allocate(limit+1)
        FileChannel.open(path,READ,NOFOLLOW_LINKS).use { channel ->
            while (buffer.hasRemaining()) {
                val n = channel.read(buffer)
                if (n < 0) break
                if (n == 0) reject()
            }
        }
        if (buffer.position() > limit) reject()
        return buffer.array().copyOf(buffer.position())
    }
    private fun requireDirectory(path: Path) {
        if (!Files.isDirectory(path,NOFOLLOW_LINKS)) reject()
    }
    private fun requireParent() = requireDirectory(directory.parent ?: reject())
    private fun profileRoot(id: UUID) = directory.resolve(id.toString())
    private fun marker(id: UUID) = "FILERION-PROFILE-1|$id".toByteArray(Charsets.UTF_8)

    @Synchronized fun read(): Snapshot? {
        requireParent()
        if (Files.notExists(directory,NOFOLLOW_LINKS)) return null
        requireDirectory(directory)
        // An interrupted initialization must never look like a fresh install.
        val bytes = readBounded(file,MAX_BYTES)
        val lines = bytes.toString(Charsets.UTF_8).split('\n')
        if (lines.size !in 3..WorkspaceAccessBroker.MAX_PROFILES+2) reject()
        val header = lines.first().split('|')
        if (header.size != 2 || header[0] != "1") reject()
        val revision = header[1].toLongOrNull() ?: reject()
        val profiles = lines.drop(1).dropLast(1).map { row ->
            val fields = row.split('|')
            if (fields.size != 2) reject()
            try {
                Profile(UUID.fromString(fields[0]),
                    Base64.getUrlDecoder().decode(fields[1]).toString(Charsets.UTF_8))
            } catch (_: IllegalArgumentException) { reject() }
        }
        val result = Snapshot(revision,java.util.Collections.unmodifiableList(profiles))
        if (!encode(result).contentEquals(bytes)) reject()
        return result
    }

    private fun writeNew(path: Path,bytes: ByteArray) {
        FileChannel.open(path,CREATE_NEW,WRITE,NOFOLLOW_LINKS).use { channel ->
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) if (channel.write(buffer) <= 0) reject()
            channel.force(true)
        }
        if (!readBounded(path,bytes.size).contentEquals(bytes)) reject()
    }

    private fun provision(profile: Profile) {
        val root = profileRoot(profile.id)
        // No adoption of orphaned or preexisting directories.
        Files.createDirectory(root)
        writeNew(root.resolve("owner.v1"),marker(profile.id))
        for (kind in Partition.entries) Files.createDirectory(root.resolve(kind.leaf))
    }

    @Synchronized fun initialize(label: String): Snapshot {
        if (!validLabel(label) || read() != null) reject()
        val first = Profile(UUID.randomUUID(),label)
        val snapshot = Snapshot(1,listOf(first))
        val bytes = encode(snapshot)
        Files.createDirectory(directory)
        provision(first)
        writeNew(file,bytes)
        if (read() != snapshot) reject()
        return snapshot
    }

    @Synchronized fun add(expected: Snapshot,label: String): Snapshot {
        if (!validLabel(label) || read() != expected ||
            expected.profiles.size >= WorkspaceAccessBroker.MAX_PROFILES) reject()
        val profile = Profile(UUID.randomUUID(),label)
        val next = Snapshot(expected.revision+1,
            java.util.Collections.unmodifiableList(expected.profiles+profile))
        val bytes = encode(next)
        // If interrupted, an unlisted orphan may remain; never infer
        // ownership from its presence and never automatically remove it.
        provision(profile)
        val temp = directory.resolve(".catalog-${UUID.randomUUID()}.tmp")
        writeNew(temp,bytes)
        if (read() != expected) reject()
        Files.move(temp,file,ATOMIC_MOVE,REPLACE_EXISTING)
        if (read() != next) reject()
        return next
    }

    /** Resolve only catalogued, currently observed partition locations.
     * Missing/altered ownership markers and symlink substitutions refuse.
     * No path creation, fallback to legacy storage, or grant issuance. */
    @Synchronized fun partition(expected: Snapshot,id: UUID,kind: Partition): Path {
        if (read() != expected || expected.profiles.none { it.id == id }) reject()
        val root = profileRoot(id)
        requireDirectory(root)
        val ownership = marker(id)
        if (!readBounded(root.resolve("owner.v1"),ownership.size).contentEquals(ownership)) reject()
        val path = root.resolve(kind.leaf)
        requireDirectory(path)
        return path
    }

    companion object { const val MAX_BYTES = 16384 }
}
