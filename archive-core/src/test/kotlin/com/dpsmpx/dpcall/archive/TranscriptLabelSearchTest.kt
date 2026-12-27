// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TranscriptLabelSearchTest {
    @get:Rule val folder = TemporaryFolder()
    private val secret = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val root by lazy { folder.root.toPath() }
    private var now = 0L
    private fun open() = AuthorizedArchive(EncryptedArchiveStore(root, secret) { ++now },
        ArchiveSessionPolicy({ 0L }).apply { authenticated() })
    private val archive by lazy { open() }
    private val model = AsrModel("fixture", "1", "test", "test", "a".repeat(64), 1)
    private val form = ArchiveSearchInput("срок оплаты", fileQuery = "проект", includeLabels = true)
    private val draft = RecordingLabelDraft("Северный проект", listOf("ＷＯＲＫ", "Декабрь"))
    private val day = LocalDate.of(2024, 2, 29)

    private fun add(n: Int, name: String = "$n.wav", line: String = "Срок оплаты завтра",
                    date: LocalDate = day, speaker: String? = null, count: Int = 1): ArchiveRecording {
        val time = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val record = (archive.import(AudioSource(name, modifiedAtMs = time) {
            ByteArrayInputStream(byteArrayOf(n.toByte()))
        }) as ImportResult.Added).recording
        archive.saveTranscript(record.id, LocalTranscript(model, List(count) {
            TranscriptSegment(it * 10L, it * 10L + 9, line, speaker)
        }))
        return record
    }

    @Test fun labelScopeIsOptInAndStillRequiresTranscriptMatch() {
        val title = add(1)
        val tag = add(2)
        val filename = add(3, "Проект.wav")
        val unrelated = add(4, line = "Не подходит")
        archive.updateRecordingLabel(title, null, draft)
        archive.updateRecordingLabel(tag, null, RecordingLabelDraft("", listOf("ПРОЕКТЫ")))
        archive.updateRecordingLabel(unrelated, null, draft)
        val plain = archive.searchAvailableTranscripts(form.copy(includeLabels = false))
        assertEquals(filename.id, plain.hits.single().recordingId)
        assertTrue(plain.labels.isEmpty())
        val result = archive.searchAvailableTranscripts(form)
        assertEquals(listOf(filename.id, tag.id, title.id), result.hits.map { it.recordingId })
        assertEquals(setOf(title.id, tag.id), result.labels.keys)
        assertEquals(draft, result.labels.getValue(title.id).draft)
        assertEquals(title.id, archive.searchAvailableTranscripts(form.copy(fileQuery = "  work  ")).hits.single().recordingId)
        assertTrue(archive.searchAvailableTranscripts(form.copy(fileQuery = "несуществующий")).hits.isEmpty())
        assertTrue(archive.searchAvailableTranscripts(form.copy(query = "проект")).hits.isEmpty())
    }

    @Test fun expandedFilterPreservesFilenameWordsAndYoNormalization() {
        val record = add(1, "СЧЁТ по заказу.wav")
        for (include in listOf(false, true)) {
            val result = archive.searchAvailableTranscripts(form.copy(fileQuery = "заказ счет", includeLabels = include))
            assertEquals(record.id, result.hits.single().recordingId)
        }
    }

    @Test fun changingAndRemovingLabelsTakesEffectWithWarmTranscriptIndex() {
        val record = add(1)
        assertTrue(archive.searchAvailableTranscripts(form).hits.isEmpty())
        val first = archive.updateRecordingLabel(record, null, draft)
        assertEquals(first, archive.searchAvailableTranscripts(form).labels[record.id])
        val updated = archive.updateRecordingLabel(record, first, RecordingLabelDraft("Дом", listOf("Работа")))
        assertTrue(archive.searchAvailableTranscripts(form).hits.isEmpty())
        val other = form.copy(fileQuery = "работа")
        assertEquals(updated, archive.searchAvailableTranscripts(other).labels[record.id])
        archive.updateRecordingLabel(record, updated, null)
        assertTrue(archive.searchAvailableTranscripts(other).hits.isEmpty())
    }

    @Test fun filtersRunBeforeLimitAndOnlyReturnedLabelsLeaveTheSearch() {
        val target = add(1, line = "сроки оплаты", speaker = "speaker-1")
        val older = add(2, date = day.minusDays(1), speaker = "speaker-1")
        val wrongSpeaker = add(3)
        for (item in listOf(target, older, wrongSpeaker)) archive.updateRecordingLabel(item, null, draft)
        add(4, count = 250, speaker = "speaker-1")
        for (order in TranscriptSort.entries) {
            val request = form.copy(speaker = 1, dateRange = TranscriptDateRange(day, day), sort = order)
            for (input in listOf(request.copy(wordPrefixes = true), request.copy(fuzzyEdits = 1))) {
                val result = archive.searchAvailableTranscripts(input, 1)
                assertEquals(target.id, result.hits.single().recordingId)
                assertEquals(setOf(target.id), result.labels.keys)
            }
            assertTrue(archive.searchAvailableTranscripts(request.copy(phraseOnly = true)).hits.isEmpty())
        }
    }

    @Test fun damagedLabelsAreNeverReadForBlankOrFileOnlyFiltersAndCannotBroadenSearch() {
        val record = add(1, "проект.wav")
        archive.updateRecordingLabel(record, null, draft)
        val file = root.resolve("recording-labels.enc")
        val original = Files.readAllBytes(file)
        val damaged = original.clone().apply { this[lastIndex] = (last().toInt() xor 1).toByte() }
        Files.write(file, damaged)
        for (request in listOf(form.copy(fileQuery = "  "), form.copy(includeLabels = false))) {
            val report = archive.searchAvailableTranscripts(request)
            assertEquals(record.id, report.hits.single().recordingId)
            assertTrue(report.labels.isEmpty())
        }
        assertThrows(SearchLabelsUnavailableException::class.java) { archive.searchAvailableTranscripts(form) }
        assertArrayEquals(damaged, Files.readAllBytes(file))
        Files.write(file, original)
        assertEquals(record.id, archive.searchAvailableTranscripts(form).hits.single().recordingId)
    }

    @Test fun partialCatalogDropsUnavailableLabelsAndReportsCoverage() {
        val good = add(1)
        val bad = add(2)
        for (record in listOf(good, bad)) archive.updateRecordingLabel(record, null, draft)
        archive.revoke()
        Files.write(root.resolve(bad.id.toString()).resolve("meta.enc"), byteArrayOf(1))
        val report = open().searchAvailableTranscripts(form)
        assertEquals(1, report.metadataFailures)
        assertEquals(good.id, report.hits.single().recordingId)
        assertEquals(setOf(good.id), report.labels.keys)
    }

    @Test fun revocationAndCancellationDuringMetadataSelectionAreNotLabelErrors() {
        archive.updateRecordingLabel(add(1), null, draft)
        var calls = 0
        assertThrows(CancellationException::class.java) { archive.searchAvailableTranscripts(form) { ++calls == 5 } }
        assertEquals(1, archive.searchAvailableTranscripts(form).hits.size)
        calls = 0
        assertThrows(SecurityException::class.java) {
            archive.searchAvailableTranscripts(form) { if (++calls == 5) archive.revoke(); false }
        }
        assertThrows(SecurityException::class.java) { archive.searchAvailableTranscripts(form) { true } }
    }
}
