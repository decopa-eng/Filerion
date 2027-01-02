package com.decopa.filerion.core

import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class ProfileCatalogTest {
    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected catalog admission") } catch (_: IOException) {}
    }

    @Test fun immutableIdsAndSeparatePartitionsSurviveReopenWithoutLabelAuthority() {
        val root = Files.createTempDirectory("profile-catalog")
        try {
            val path = root.resolve("profiles")
            val catalog = ProfileCatalog(path)
            assertNull(catalog.read())
            assertFalse(Files.exists(path))
            val first = catalog.initialize("Same label")
            val a = first.profiles.single()
            val second = catalog.add(first,"Same label")
            val b = second.profiles.last()
            assertNotEquals(a.id,b.id)
            val reopened = ProfileCatalog(path)
            assertEquals(second,reopened.read())
            denied { reopened.partition(first,a.id,ProfileCatalog.Partition.DERIVATIVES) }
            denied { reopened.add(first,"Stale") }
            denied { reopened.partition(second,UUID.randomUUID(),ProfileCatalog.Partition.VAULT) }
            val ap = reopened.partition(second,a.id,ProfileCatalog.Partition.DERIVATIVES)
            val bp = reopened.partition(second,b.id,ProfileCatalog.Partition.DERIVATIVES)
            assertNotEquals(ap,bp)
            Files.write(ap.resolve("fixture"),byteArrayOf(1))
            assertFalse(Files.exists(bp.resolve("fixture")))
            for (kind in ProfileCatalog.Partition.entries) {
                assertNotEquals(reopened.partition(second,a.id,kind),reopened.partition(second,b.id,kind))
            }
            denied { reopened.initialize("Replacement") }
            assertEquals(second,reopened.read())
        } finally { root.toFile().deleteRecursively() }
    }

    @Test fun corruptCatalogAndInterruptedInitializationNeverResetOrAdoptStorage() {
        val root = Files.createTempDirectory("profile-catalog")
        try {
            val path = root.resolve("profiles")
            val catalog = ProfileCatalog(path)
            denied { catalog.initialize(" ") }
            assertFalse(Files.exists(path))
            Files.createDirectory(path)
            Files.write(path.resolve("orphan"),byteArrayOf(7))
            denied { catalog.read() }
            denied { catalog.initialize("New") }
            assertArrayEquals(byteArrayOf(7),Files.readAllBytes(path.resolve("orphan")))
            val clean = root.resolve("clean")
            val valid = ProfileCatalog(clean)
            val snapshot = valid.initialize("Valid")
            val file = clean.resolve("catalog.v1")
            val original = Files.readAllBytes(file)
            val damaged = original.copyOf().apply { this[lastIndex] = 0 }
            Files.write(file,damaged)
            denied { valid.read() }
            denied { valid.add(snapshot,"Other") }
            denied { valid.initialize("Reset") }
            assertArrayEquals(damaged,Files.readAllBytes(file))
        } finally { root.toFile().deleteRecursively() }
    }

    @Test fun ownerMarkerAndSymlinkSubstitutionFailClosed() {
        val root = Files.createTempDirectory("profile-catalog")
        try {
            val path = root.resolve("profiles")
            val catalog = ProfileCatalog(path)
            val snapshot = catalog.add(catalog.initialize("A"),"B")
            val a = snapshot.profiles.first().id
            val b = snapshot.profiles.last().id
            val ap = catalog.partition(snapshot,a,ProfileCatalog.Partition.VAULT)
            val bp = catalog.partition(snapshot,b,ProfileCatalog.Partition.VAULT)
            Files.delete(ap)
            Files.createSymbolicLink(ap,bp)
            denied { catalog.partition(snapshot,a,ProfileCatalog.Partition.VAULT) }
            assertTrue(Files.isDirectory(bp))
            val marker = path.resolve(a.toString()).resolve("owner.v1")
            Files.write(marker,Files.readAllBytes(path.resolve(b.toString()).resolve("owner.v1")))
            denied { catalog.partition(snapshot,a,ProfileCatalog.Partition.RECOVERY) }
            assertEquals(snapshot,catalog.read())
            assertTrue(Files.isDirectory(catalog.partition(snapshot,b,ProfileCatalog.Partition.RECOVERY)))
        } finally { root.toFile().deleteRecursively() }
    }
}
