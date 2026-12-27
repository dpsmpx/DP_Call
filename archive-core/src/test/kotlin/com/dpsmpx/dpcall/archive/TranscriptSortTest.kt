// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TranscriptSortTest {
    @get:Rule val folder = TemporaryFolder()
    private val model = AsrModel("fixture", "1", "test", "test", "a".repeat(64), 1)
    private val newest = TranscriptSearchFilter(sort = TranscriptSort.NEWEST)
    private val oldest = newest.copy(sort = TranscriptSort.OLDEST)

    private fun record(n: Int, date: Long?, imported: Long = 1L) =
        ArchiveRecording(UUID(0, n.toLong()), "$n.wav", 1, "b".repeat(64), imported, date)

    private fun TranscriptIndex.put(record: ArchiveRecording, vararg lines: String) {
        add(record, LocalTranscript(model, lines.mapIndexed { i, line ->
            TranscriptSegment(i * 10L, i * 10L + 9, line, if (i % 2 == 0) "speaker-1" else null)
        })) { false }
    }

    @Test fun changingOrderOnCachedIndexUsesFileDateThenImportFallback() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        var clock = 200L
        val archive = AuthorizedArchive(EncryptedArchiveStore(folder.root.toPath(), key) { clock++ },
            ArchiveSessionPolicy({ 0L }).apply { authenticated() })
        fun save(n: Int, modified: Long?): UUID {
            val item = archive.import(AudioSource("$n.wav", modifiedAtMs = modified) {
                ByteArrayInputStream(byteArrayOf(n.toByte()))
            }) as ImportResult.Added
            archive.saveTranscript(item.recording.id, LocalTranscript(model, listOf(TranscriptSegment(1, 2, "счёт"))))
            return item.recording.id
        }
        val a = save(1, 300)
        val b = save(2, null)
        val c = save(3, 100)
        assertEquals(listOf(c, b, a), archive.searchTranscripts("счет").map { it.recordingId })
        assertEquals(listOf(a, b, c), archive.searchAvailableTranscripts("счет", newest).hits.map { it.recordingId })
        assertEquals(listOf(c, b, a), archive.searchTranscripts("счет", oldest).map { it.recordingId })
        val d = save(4, 150)
        assertEquals(listOf(c, d, b, a), archive.searchAvailableTranscripts("счет", oldest).hits.map { it.recordingId })
        assertEquals(a, archive.searchTranscripts("счет", newest, 1).single().recordingId)
        archive.revoke()
        assertThrows(SecurityException::class.java) { archive.searchTranscripts("счет", newest) }
    }

    @Test fun fullPageOfExactHitsCannotHideMoreRecentPrefixOrFuzzyMatches() {
        val index = TranscriptIndex {}
        index.put(record(1, 1), *Array(250) { "оплата" })
        index.put(record(2, 2), "оплатами", "оплатами позже")
        index.put(record(3, 3), "оплта")
        index.put(record(4, 4), "аплато")
        val prefix = newest.copy(wordPrefixes = true)
        val fuzzy = newest.copy(fuzzyEdits = 2)
        assertEquals(1L, index.search("оплата", 1, fuzzy.copy(sort = TranscriptSort.RELEVANCE)).single().recordingId.leastSignificantBits)
        assertEquals(2L, index.search("оплата", 1, prefix).single().recordingId.leastSignificantBits)
        assertEquals(listOf(4L, 3L, 2L), index.search("оплата", 3, fuzzy).map { it.recordingId.leastSignificantBits })
        assertEquals(3L, index.search("оплата", 1, fuzzy.copy(fuzzyEdits = 1)).single().recordingId.leastSignificantBits)
        assertEquals(1L, index.search("оплата", 1, oldest.copy(fuzzyEdits = 2)).single().recordingId.leastSignificantBits)
    }

    @Test fun phraseBonusOnlyAffectsRelevanceWhilePhraseFilterAlwaysApplies() {
        val index = TranscriptIndex {}
        index.put(record(1, 5), "срок оплаты")
        index.put(record(2, 7), "оплаты срок", "срок до оплаты")
        assertEquals("срок оплаты", index.search("срок оплаты", 1).single().text)
        assertEquals("оплаты срок", index.search("срок оплаты", 1, newest).single().text)
        assertEquals("срок оплаты", index.search("срок оплаты", 1, newest.copy(phraseOnly = true)).single().text)
        assertEquals("срок до оплаты", index.search("срок оплаты", 1, newest.copy(unknownSpeakerOnly = true)).single().text)
    }

    @Test fun tiesGroupByRecordingAndKeepSegmentsInPlaybackOrder() {
        val index = TranscriptIndex {}
        for (n in listOf(2, 1)) index.put(record(n, 100), "42 $n a", "42 $n b", "42 $n c")
        for (order in listOf(newest, oldest)) {
            assertEquals(listOf("42 1 a", "42 1 b", "42 1 c", "42 2 a"),
                index.search("42", 4, order.copy(fuzzyEdits = 2)).map { it.text })
            assertEquals(listOf("42 2 a", "42 2 c"), index.search("42", 4,
                order.copy(recordingIds = setOf(UUID(0, 2)), speakerNumber = 1)).map { it.text })
        }
    }

    @Test fun boundedSelectionMatchesIndependentFullSortAcrossAllModes() {
        val random = Random(148)
        val index = TranscriptIndex {}
        val dates = mutableMapOf<UUID, Long>()
        val lines = listOf("срок оплаты", "оплаты срок", "сроки оплаты", "срок оплты", "срок аплато", "нет")
        val corpus = mutableListOf<TranscriptHit>()
        for (n in (1..180).shuffled(random)) {
            val rec = record(n, random.nextLong(25))
            dates[rec.id] = requireNotNull(rec.sourceModifiedAtMs)
            val text = Array(5) { lines.random(random) }
            index.put(rec, *text)
            text.forEachIndexed { i, line ->
                corpus.add(TranscriptHit(rec.id, i * 10L, i * 10L + 9, line, if (i % 2 == 0) "speaker-1" else null))
            }
        }
        for (sort in listOf(TranscriptSort.NEWEST, TranscriptSort.OLDEST)) {
            val input = ArchiveSearchInput("срок оплаты", sort = sort)
            val cases = listOf(input to setOf(0, 1), input.copy(phraseOnly = true) to setOf(0),
                input.copy(wordPrefixes = true) to setOf(0, 1, 2),
                input.copy(fuzzyEdits = 1) to setOf(0, 1, 2, 3),
                input.copy(fuzzyEdits = 2) to setOf(0, 1, 2, 3, 4))
            for ((form, accepted) in cases) {
                val expected = corpus.filter { lines.indexOf(it.text) in accepted }.sortedWith(
                    compareBy<TranscriptHit> { dates.getValue(it.recordingId) * if (sort == TranscriptSort.NEWEST) -1 else 1 }
                        .thenBy { it.recordingId }.thenBy { it.startMs })
                for (limit in listOf(1, 17, 50, 200)) {
                    assertEquals("$form / $limit", expected.take(limit), index.search(form.query, limit, form.filter(null)))
                }
            }
        }
    }

    @Test fun accessAndCancellationAreCheckedAfterFillingTheHeap() {
        for (filter in listOf(newest, oldest.copy(wordPrefixes = true), newest.copy(fuzzyEdits = 2))) {
            var allowed = true
            val index = TranscriptIndex { if (!allowed) throw SecurityException("locked") }
            index.put(record(1, 1), *Array(2000) { "оплата" })
            var checks = 0
            assertThrows(CancellationException::class.java) { index.search("оплата", 1, filter) { ++checks == 22 } }
            checks = 0
            assertThrows(SecurityException::class.java) {
                index.search("оплата", 1, filter) { if (++checks == 22) allowed = false; false }
            }
        }
    }
}
