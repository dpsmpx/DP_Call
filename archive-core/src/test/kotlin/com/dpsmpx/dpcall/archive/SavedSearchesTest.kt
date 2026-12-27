// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SavedSearchesTest {
    @get:Rule val folder = TemporaryFolder()
    private val secret = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val root by lazy { folder.newFolder().toPath() }
    private val file get() = root.resolve("saved-searches.enc")
    private val form = ArchiveSearchInput("Срок оплаты", true, "private-fixture.wav", -1)
    private fun archive(path: Path = root) = AuthorizedArchive(EncryptedArchiveStore(path, secret),
        ArchiveSessionPolicy({ 0L }).apply { authenticated() })

    @Test fun noHistoryUntilExplicitSave() {
        val active = archive()
        active.searchAvailableTranscripts(form.query)
        assertTrue(active.savedSearches().isEmpty())
        assertFalse(Files.exists(file))
        assertTrue(ArchiveBackup.allowed("saved-searches.enc"))
        assertFalse(ArchiveBackup.allowed(".saved-searches-temp.part"))
    }

    @Test fun reopensWithAllFiltersEncryptedAndReturnsNewestFirst() {
        val active = archive()
        val forms = listOf(form, form.copy(phraseOnly = false), form.copy(fileQuery = ""),
            form.copy(speaker = 0), form.copy(speaker = SpeakerLabels.MAX_SPEAKERS))
        forms.forEach { active.saveSearch(it) }
        val rows = archive().savedSearches()
        assertEquals(forms.reversed(), rows.map { it.input })
        assertFalse(String(Files.readAllBytes(file), Charsets.UTF_8).contains(form.fileQuery))
        assertFalse(rows.last().toString().contains(form.query))
        assertThrows(IllegalArgumentException::class.java) { active.saveSearch(form) }
        assertEquals(rows, active.savedSearches())
    }

    @Test fun staleRemovalCannotDeleteReplacementOrOtherForm() {
        val active = archive()
        val old = active.saveSearch(form).single()
        val other = active.saveSearch(form.copy(speaker = 0)).first()
        assertThrows(IllegalArgumentException::class.java) { active.deleteSearch(old.copy(input = other.input)) }
        assertEquals(listOf(other), active.deleteSearch(old))
        val replacement = active.saveSearch(form)
        assertNotEquals(old.id, replacement.first().id)
        assertThrows(IllegalArgumentException::class.java) { active.deleteSearch(old) }
        assertEquals(replacement, archive().savedSearches())
    }

    @Test fun rejectUnusableOrMalformedInput() {
        for (text in listOf("", "   ", "!", "abc\n", "a\u0000", "b\uD800",
                (0..32).joinToString(" "))) {
            assertFalse(SavedSearches.valid(form.copy(query = text)))
            assertThrows(IllegalArgumentException::class.java) { archive().saveSearch(form.copy(query = text)) }
        }
        assertFalse(SavedSearches.valid(form.copy(fileQuery = "a\rb")))
        assertTrue(SavedSearches.valid(form.copy(query = (1..32).joinToString(" "))))
        assertTrue(SavedSearches.valid(form.copy(query = "ёлка еЛка ".repeat(40))))
        assertFalse(Files.exists(file))
    }

    @Test fun maximumRowsAndEncodedSize() {
        val rows = List(SavedSearches.MAX_ENTRIES) {
            SavedSearch(UUID.randomUUID(), form.copy(query = "界".repeat(511) + ('а' + it), fileQuery = "語".repeat(256)))
        }
        val bytes = ByteArrayOutputStream().also { SavedSearchCodec.write(rows, it) {} }.toByteArray()
        assertTrue(bytes.size <= SavedSearchCodec.MAX_BYTES)
        assertEquals(rows, SavedSearchCodec.read(ByteArrayInputStream(bytes)) {})
        assertThrows(IllegalArgumentException::class.java) { SavedSearches.update(rows, form, null) {} }
        assertEquals(rows.drop(1), SavedSearches.update(rows, null, rows.first()) {})
    }

    @Test fun rejectInvalidBinaryFieldsAndDuplicates() {
        val row = SavedSearch(UUID.randomUUID(), ArchiveSearchInput("abc"))
        val data = ByteArrayOutputStream().also { SavedSearchCodec.write(listOf(row), it) {} }.toByteArray()
        for (bad in listOf(data + 1.toByte(), data.copyOf(data.size - 1),
                data.clone().apply { this[3] = 2 }, data.clone().apply { this[7] = 33 },
                data.clone().apply { this[29] = 2 },
                data.clone().apply { ByteBuffer.wrap(this).putInt(size - 4, Int.MAX_VALUE) },
                (data + data.copyOfRange(8, data.size)).apply { this[7] = 2 })) {
            assertThrows(Exception::class.java) { SavedSearchCodec.read(ByteArrayInputStream(bad)) {} }
        }
        assertThrows(IllegalArgumentException::class.java) {
            SavedSearches.validate(listOf(row, row.copy(input = form))) {}
        }
    }

    @Test fun cancellationAndRevocationPreserveStoredForms() {
        val active = archive()
        val row = active.saveSearch(form).single()
        assertThrows(CancellationException::class.java) { active.savedSearches { true } }
        assertThrows(CancellationException::class.java) { active.deleteSearch(row) { true } }
        assertThrows(CancellationException::class.java) {
            active.saveSearch(form.copy(speaker = 1)) {
                Files.newDirectoryStream(root, ".saved-searches-*.part").use { it.iterator().hasNext() }
            }
        }
        assertFalse(Files.newDirectoryStream(root, ".saved-searches-*.part").use { it.iterator().hasNext() })
        active.revoke()
        assertThrows(SecurityException::class.java) { active.saveSearch(form.copy(speaker = 2)) }
        assertThrows(SecurityException::class.java) { active.savedSearches() }
        assertThrows(SecurityException::class.java) { active.deleteSearch(row) }
        assertEquals(listOf(row), archive().savedSearches())
    }

    @Test fun damagedLedgerFailsClosedAndSurvivesWriteAttempt() {
        val active = archive()
        val row = active.saveSearch(form).single()
        val damaged = Files.readAllBytes(file).apply { this[lastIndex] = (last().toInt() xor 1).toByte() }
        Files.write(file, damaged)
        assertThrows(Exception::class.java) { active.savedSearches() }
        assertThrows(Exception::class.java) { active.saveSearch(form.copy(speaker = 0)) }
        assertThrows(Exception::class.java) { active.deleteSearch(row) }
        assertThrows(Exception::class.java) { ArchiveRestoreValidation.validate(root, secret) }
        assertArrayEquals(damaged, Files.readAllBytes(file))
    }

    @Test fun stagingCleanupPreservesLedgerAndRejectsOtherSidecars() {
        val active = archive()
        val saved = active.saveSearch(form)
        val temp = Files.createFile(root.resolve(".saved-searches-test.part"))
        val store = EncryptedArchiveStore(root, secret)
        store.discardInterruptedImports()
        assertFalse(Files.exists(temp))
        assertEquals(saved, active.savedSearches())
        Files.copy(file, root.resolve("analysis-templates.enc"))
        assertThrows(Exception::class.java) { active.analysisTemplates() }
    }

    @Test fun m142FormsRemainCompatibleUntilPrefixModeIsExplicitlySaved() {
        // M142 v1 fixture with an exact phrase, file filter and unknown speaker.
        val legacy = byteArrayOf(0,0,0,1, 0,0,0,1) + ByteArray(16) +
            byteArrayOf(0,1,97, 1, 0,1,98, -1,-1,-1,-1)
        val old = SavedSearchCodec.read(ByteArrayInputStream(legacy)) {}
        assertEquals(ArchiveSearchInput("a", true, "b", -1), old.single().input)
        fun bytes(rows: List<SavedSearch>) = ByteArrayOutputStream().also {
            SavedSearchCodec.write(rows, it) {}
        }.toByteArray()
        assertArrayEquals(legacy, bytes(old))
        val added = SavedSearches.update(old, old.single().input.copy(phraseOnly = false, wordPrefixes = true), null) {}
        val encoded = bytes(added)
        assertEquals(2, ByteBuffer.wrap(encoded).int)
        assertEquals(added, SavedSearchCodec.read(ByteArrayInputStream(encoded)) {})
        assertThrows(IllegalArgumentException::class.java) {
            SavedSearchCodec.read(ByteArrayInputStream(encoded.clone().apply { this[27] = 3 })) {}
        }
        assertArrayEquals(legacy, bytes(SavedSearches.update(added, null, added.first()) {}))
    }

    @Test fun sameWordsCanBeSavedInAllThreeModes() {
        val active = archive()
        val normal = form.copy(phraseOnly = false)
        val prefixes = normal.copy(wordPrefixes = true)
        listOf(form, normal, prefixes).forEach { active.saveSearch(it) }
        val rows = archive().savedSearches()
        assertEquals(listOf(prefixes, normal, form), rows.map { it.input })
        assertThrows(IllegalArgumentException::class.java) { active.saveSearch(prefixes) }
        assertEquals(rows.drop(1), active.deleteSearch(rows.first()))
    }

    @Test fun fuzzyModeIsVersionedWithoutChangingOlderSavedForms() {
        fun encode(rows: List<SavedSearch>) = ByteArrayOutputStream().also {
            SavedSearchCodec.write(rows, it) {}
        }.toByteArray()
        val normal = ArchiveSearchInput("a")
        val old = listOf(SavedSearch(UUID.randomUUID(), normal.copy(wordPrefixes = true)))
        val one = SavedSearches.update(old, normal.copy(fuzzyEdits = 1), null) {}
        val both = SavedSearches.update(one, normal.copy(fuzzyEdits = 2), null) {}
        val bytes = encode(both)
        assertEquals(3, ByteBuffer.wrap(bytes).int)
        assertEquals(both, SavedSearchCodec.read(ByteArrayInputStream(bytes)) {})
        for (invalid in listOf(bytes.clone().apply { this[3] = 2 }, bytes.clone().apply { this[27] = 5 },
                encode(old).apply { this[3] = 3 })) {
            assertThrows(IllegalArgumentException::class.java) {
                SavedSearchCodec.read(ByteArrayInputStream(invalid)) {}
            }
        }
        assertArrayEquals(encode(old), encode(SavedSearches.update(one, null, one.first()) {}))
    }

    @Test fun dateSortIsVersionedAndRemovingItRestoresOlderEncoding() {
        fun encode(rows: List<SavedSearch>) = ByteArrayOutputStream().also {
            SavedSearchCodec.write(rows, it) {}
        }.toByteArray()
        val old = listOf(SavedSearch(UUID.randomUUID(), form.copy(phraseOnly = false, fuzzyEdits = 2)))
        val dated = SavedSearches.update(old, form.copy(sort = TranscriptSort.NEWEST), null) {}
        val all = SavedSearches.update(dated, form.copy(sort = TranscriptSort.OLDEST), null) {}
        val encoded = encode(all)
        assertEquals(4, ByteBuffer.wrap(encoded).int)
        assertEquals(all, SavedSearchCodec.read(ByteArrayInputStream(encoded)) {})
        assertEquals(3, ByteBuffer.wrap(encode(old)).int)
        assertArrayEquals(encode(old), encode(SavedSearches.update(dated, null, dated.first()) {}))
        val single = encode(listOf(dated.first()))
        for (invalid in listOf(single.clone().apply { this[lastIndex] = 3 },
                single.clone().apply { this[lastIndex] = 0 }, single.clone().apply { this[3] = 3 },
                single.copyOf(single.size - 1))) {
            assertThrows(Exception::class.java) { SavedSearchCodec.read(ByteArrayInputStream(invalid)) {} }
        }
    }

    @Test fun inclusiveAndOpenDateRangesRoundTripAndRestoreV4AfterRemoval() {
        fun encode(rows: List<SavedSearch>) = ByteArrayOutputStream().also {
            SavedSearchCodec.write(rows, it) {}
        }.toByteArray()
        val day = LocalDate.of(2024, 2, 29)
        val sorted = form.copy(sort = TranscriptSort.NEWEST)
        val old = listOf(SavedSearch(UUID.randomUUID(), sorted))
        val ranges = listOf(TranscriptDateRange(day), TranscriptDateRange(through = day),
            TranscriptDateRange(day, day), TranscriptDateRange(day, day.plusDays(2)))
        val rows = ranges.fold(old) { current, dates ->
            SavedSearches.update(current, sorted.copy(dateRange = dates), null) {}
        }
        val bytes = encode(rows)
        assertEquals(5, ByteBuffer.wrap(bytes).int)
        assertEquals(rows, SavedSearchCodec.read(ByteArrayInputStream(bytes)) {})
        var remaining = rows
        repeat(ranges.size) { remaining = SavedSearches.update(remaining, null, remaining.first()) {} }
        assertArrayEquals(encode(old), encode(remaining))
        assertEquals(4, ByteBuffer.wrap(encode(remaining)).int)
    }

    @Test fun malformedDateBoundsAndNoncanonicalVersionAreRejected() {
        val day = LocalDate.of(2024, 2, 29)
        val entry = SavedSearch(UUID.randomUUID(), form.copy(dateRange = TranscriptDateRange(day, day)))
        val bytes = ByteArrayOutputStream().also { SavedSearchCodec.write(listOf(entry), it) {} }.toByteArray()
        fun bounds(from: Int, through: Int) = bytes.clone().apply {
            ByteBuffer.wrap(this, size - 8, 8).putInt(from).putInt(through)
        }
        for (invalid in listOf(bounds(1, 0), bounds(Int.MIN_VALUE, Int.MIN_VALUE),
                bounds(Int.MIN_VALUE, Int.MAX_VALUE), bounds(Int.MIN_VALUE + 1, 0),
                bytes.copyOf(bytes.size - 1), bytes.clone().apply { this[3] = 4 })) {
            assertThrows(Exception::class.java) { SavedSearchCodec.read(ByteArrayInputStream(invalid)) {} }
        }
    }

    @Test fun labelFilterIsExplicitVersionedAndPreservesLegacyQueries() {
        fun encode(rows: List<SavedSearch>) = ByteArrayOutputStream().also {
            SavedSearchCodec.write(rows, it) {}
        }.toByteArray()
        val previous = form.copy(dateRange = TranscriptDateRange(LocalDate.of(2024, 2, 29)),
            sort = TranscriptSort.OLDEST)
        val old = listOf(SavedSearch(UUID.randomUUID(), previous))
        val both = SavedSearches.update(old, previous.copy(includeLabels = true), null) {}
        val encoded = encode(both)
        assertEquals(6, ByteBuffer.wrap(encoded).int)
        assertEquals(both, SavedSearchCodec.read(ByteArrayInputStream(encoded)) {})
        assertEquals(5, ByteBuffer.wrap(encode(old)).int)
        assertArrayEquals(encode(old), encode(SavedSearches.update(both, null, both.first()) {}))
        val single = encode(both.take(1))
        for (invalid in listOf(single.clone().apply { this[lastIndex] = 2 },
                single.clone().apply { this[lastIndex] = 0 }, single.clone().apply { this[3] = 5 },
                single.copyOf(single.size - 1))) {
            assertThrows(Exception::class.java) { SavedSearchCodec.read(ByteArrayInputStream(invalid)) {} }
        }
    }

    @Test fun explicitSourceRoundTripsAndRemovalRestoresVersionSix() {
        fun encode(rows: List<SavedSearch>) = ByteArrayOutputStream().also {
            SavedSearchCodec.write(rows, it) {}
        }.toByteArray()
        val previous = form.copy(includeLabels = true, sort = TranscriptSort.NEWEST,
            dateRange = TranscriptDateRange(LocalDate.of(2024, 2, 29)))
        val old = listOf(SavedSearch(UUID.randomUUID(), previous))
        val legacy = encode(old)
        assertEquals(6, ByteBuffer.wrap(legacy).int)
        assertEquals(TranscriptSource.ALL, SavedSearchCodec.read(ByteArrayInputStream(legacy)) {}.single().input.source)
        var rows = old
        for (source in listOf(TranscriptSource.P2P, TranscriptSource.SYSTEM, TranscriptSource.UNLINKED)) {
            rows = SavedSearches.update(rows, previous.copy(source = source), null) {}
        }
        val bytes = encode(rows)
        assertEquals(7, ByteBuffer.wrap(bytes).int)
        assertEquals(rows, SavedSearchCodec.read(ByteArrayInputStream(bytes)) {})
        val single = encode(rows.take(1))
        for (invalid in listOf(single.clone().apply { this[lastIndex] = 4 },
                single.clone().apply { this[lastIndex] = 0 }, single.clone().apply { this[3] = 6 },
                single.copyOf(single.size - 1))) {
            assertThrows(Exception::class.java) { SavedSearchCodec.read(ByteArrayInputStream(invalid)) {} }
        }
        repeat(3) { rows = SavedSearches.update(rows, null, rows.first()) {} }
        assertArrayEquals(legacy, encode(rows))
    }

    @Test fun backupRoundTripWithAndWithoutSearches() {
        val active = archive()
        for (input in listOf(null, form, form.copy(phraseOnly = false, wordPrefixes = true),
            form.copy(phraseOnly = false, fuzzyEdits = 2), form.copy(sort = TranscriptSort.OLDEST),
            form.copy(dateRange = TranscriptDateRange(LocalDate.of(2024, 2, 29))), form.copy(includeLabels = true),
            form.copy(source = TranscriptSource.SYSTEM))) {
            val rows = if (input == null) emptyList() else active.saveSearch(input)
            val password = "backup-fixture-password".toCharArray()
            val bytes = ByteArrayOutputStream().also { active.exportBackup(it, password) }.toByteArray()
            val parent = folder.newFolder().toPath()
            val staged = ArchiveBackup.stage(ByteArrayInputStream(bytes), password, parent)
            try {
                ArchiveBackup.validateStaged(staged, password)
                val raw = PasswordKeyEnvelope.unwrap(password, staged.passwordEnvelope)
                val store = try { EncryptedArchiveStore(staged.directory, SecretKeySpec(raw, "AES")) }
                    finally { raw.fill(0) }
                assertEquals(rows, store.readSavedSearches {})
            } finally { ArchiveGenerationLayout.discardStaging(parent, staged.directory) }
        }
    }
}
