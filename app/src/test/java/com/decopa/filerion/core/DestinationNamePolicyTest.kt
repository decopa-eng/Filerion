package com.decopa.filerion.core

import java.io.IOException
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class DestinationNamePolicyTest {
    private fun listing(vararg names: String, complete: Boolean = true) =
        DirectoryResult.Entries(names.mapIndexed { index, name ->
            DirectoryEntry(index.toString(), name, null, null, null)
        }, complete)

    @Test fun validUnicodeAndHiddenNamesPreservedExactly() {
        for (name in listOf("İstanbul.pdf", "日本語.txt", "😀.png", ".gitignore", "a b.txt")) {
            assertEquals(DestinationNamePlan.AvailableInSnapshot(name), DestinationNamePolicy.plan(name, listing()))
            CreatedDocumentName().apply { requireCurrent(name); requireCurrent(name) }
        }

        fun denied(action: () -> Unit) {
            try { action(); fail("Invalid target name accepted") }
            catch (_: IOException) {}
        }
        // A valid picker-selected name need not equal the suggested title.
        val renamedByPicker = CreatedDocumentName()
        renamedByPicker.requireCurrent("user-selected (1).txt")
        renamedByPicker.requireCurrent("user-selected (1).txt")
        denied { renamedByPicker.requireCurrent("USER-SELECTED (1).txt") }
        denied { renamedByPicker.requireCurrent("user-selected (1).txt") }
        for (invalid in listOf(null,"","../file","CON","a.","x".repeat(256))) {
            val observed = CreatedDocumentName()
            denied { observed.requireCurrent(invalid) }
            denied { observed.requireCurrent("safe.txt") }
        }
    }

    @Test fun pathAndForbiddenCharactersRejected() {
        for (name in listOf("a/b", "a\\b", "a:b", "a<b", "a>b", "a|b", "a\"b", "a?b", "a*b", "a／b")) {
            assertEquals(NameRejection.INVALID_CHARACTER, DestinationNamePolicy.rejection(name))
        }
    }

    @Test fun controlBidiAndUnpairedSurrogateRejected() {
        for (name in listOf("a\u0000b", "a\u202eb", "a\u200db", "a\u2028b", "a\uD800b")) {
            assertEquals(NameRejection.INVALID_CHARACTER, DestinationNamePolicy.rejection(name))
        }
    }

    @Test fun edgeAndEmptyNamesRejected() {
        assertEquals(NameRejection.EMPTY, DestinationNamePolicy.rejection(""))
        for (name in listOf(".", "..", "a.", " a", "a ", "a\u00a0")) {
            assertEquals(NameRejection.EDGE, DestinationNamePolicy.rejection(name))
        }
    }

    @Test fun reservedBasenamesAndCompatibilityFormsRejected() {
        for (name in listOf("CON", "nul.txt", "LPT9.txt", "COM¹.txt", "ＡＵＸ.txt", "PRN .txt", "CONIN$")) {
            assertEquals(NameRejection.RESERVED, DestinationNamePolicy.rejection(name))
        }
        assertNull(DestinationNamePolicy.rejection("COM10.txt"))
    }

    @Test fun nonCanonicalRequestNotSilentlyNormalized() {
        assertEquals(NameRejection.NON_CANONICAL, DestinationNamePolicy.rejection("e\u0301.txt"))
        assertNull(DestinationNamePolicy.rejection("é.txt"))
    }

    @Test fun byteLimitNotCharacterCount() {
        assertNull(DestinationNamePolicy.rejection("é".repeat(127) + "a"))
        assertEquals(NameRejection.TOO_LONG, DestinationNamePolicy.rejection("é".repeat(128)))
        assertEquals(NameRejection.TOO_LONG, DestinationNamePolicy.rejection("x".repeat(256)))
    }

    @Test fun partialOrOversizedListingCannotProveAvailability() {
        assertEquals(DestinationNamePlan.IncompleteListing, DestinationNamePolicy.plan("new.txt", listing(complete = false)))
        val oversized = DirectoryResult.Entries(List(513) { DirectoryEntry(it.toString(), "x$it", null, null, null) }, true)
        assertEquals(DestinationNamePlan.IncompleteListing, DestinationNamePolicy.plan("new.txt", oversized))
        val repeated = DirectoryResult.Entries(listOf(
            DirectoryEntry("same","a",null,null,null),
            DirectoryEntry("same","b",null,null,null)),true)
        assertEquals(DestinationNamePlan.IncompleteListing,DestinationNamePolicy.plan("new.txt",repeated))
    }

    @Test fun canonicalCaseAndCompatibilityCollisions() {
        assertEquals(DestinationNamePlan.Conflict("é (1).txt"),
            DestinationNamePolicy.plan("é.txt", listing("E\u0301.TXT")))
        assertEquals(DestinationNamePlan.Conflict("A (1).txt"),
            DestinationNamePolicy.plan("A.txt", listing("Ａ.txt. ")))
        assertEquals(DestinationNamePlan.Conflict("STRASSE (1).txt"),
            DestinationNamePolicy.plan("STRASSE.txt", listing("Straße.txt")))
    }

    @Test fun collisionComparisonIndependentOfDefaultLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals(DestinationNamePlan.Conflict("file (1).txt"),
                DestinationNamePolicy.plan("file.txt", listing("FILE.TXT")))
        } finally { Locale.setDefault(previous) }
    }

    @Test fun nextUnusedSuggestionPreservesExtensionAndDotfile() {
        assertEquals(DestinationNamePlan.Conflict("archive.tar (2).gz"),
            DestinationNamePolicy.plan("archive.tar.gz", listing("archive.tar.gz", "ARCHIVE.TAR (1).GZ")))
        assertEquals(DestinationNamePlan.Conflict(".env (1)"), DestinationNamePolicy.plan(".env", listing(".env")))
    }

    @Test fun boundedSuggestionsDoNotTruncateOrOverwrite() {
        val name = "x".repeat(255)
        assertEquals(DestinationNamePlan.Conflict(null), DestinationNamePolicy.plan(name, listing(name)))
        val occupied = (listOf("a.txt") + (1..32).map { "a ($it).txt" }).toTypedArray()
        assertEquals(DestinationNamePlan.Conflict(null), DestinationNamePolicy.plan("a.txt", listing(*occupied)))
    }
}
