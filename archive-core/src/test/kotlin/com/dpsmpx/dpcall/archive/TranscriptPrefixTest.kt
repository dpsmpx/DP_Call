// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import java.util.concurrent.CancellationException
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class TranscriptPrefixTest {
    private val id = UUID(1, 0)
    private val model = AsrModel("fixture", "1", "test", "test", "a".repeat(64), 1)
    private val prefix = TranscriptSearchFilter(wordPrefixes = true)
    private fun transcript(lines: List<String>) = LocalTranscript(model, lines.mapIndexed { i, line ->
        TranscriptSegment(i * 10L, i * 10L + 9, line)
    })
    private fun build(vararg lines: String, guard: () -> Unit = {}) =
        TranscriptIndex(guard).apply { add(id, transcript(lines.toList())) { false } }

    @Test fun wholePhraseThenWholeWordsThenPrefixesWithStableLimit() {
        val lines = listOf("отчёты завтра", "завтра отчёт", "отчёт завтра", "отчётность завтрашняя")
        val index = build(*lines.toTypedArray())
        val query = "отчет завтра"
        val expected = listOf(lines[2], lines[1], lines[0], lines[3])
        for (limit in 1..5) {
            assertEquals(expected.take(limit), index.search(query, limit, prefix).map { it.text })
        }
        assertEquals(expected.take(2), index.search(query).map { it.text })
        assertEquals(expected.take(1), index.search(query, filter = TranscriptSearchFilter(phraseOnly = true)).map { it.text })
    }

    @Test fun boundariesNormalizationNumbersAndAllPrefixesInOneSegment() {
        val index = build("Переоплата 2026", "Оплата", "2026", "2026 — ОПЛАТА", "СЧЁТ-2027", "счётом 201")
        assertEquals(listOf(30L), index.search("опла 202", filter = prefix).map { it.startMs })
        assertEquals(listOf(40L), index.search("202 сче", filter = prefix).map { it.startMs })
        assertEquals(listOf(40L, 50L), index.search("СЧЁ", filter = prefix).map { it.startMs })
        assertTrue(index.search("плат", filter = prefix).isEmpty())
        assertTrue(index.search("сче").isEmpty())
    }

    @Test fun overlappingAndRepeatedPrefixesDoNotDuplicateRows() {
        val index = build("договариваемся договор договора", "дорога дом", "договор", "дом договор")
        assertEquals(listOf(0L, 20L, 30L), index.search("д до дог дого дог", filter = prefix).map { it.startMs })
        assertEquals(listOf(30L), index.search("дом дог д", filter = prefix).map { it.startMs })
        assertEquals(listOf(0L, 10L, 20L, 30L), index.search("д", filter = prefix).map { it.startMs })
    }

    @Test fun speakerAndRecordingSelectionAppliesToBothPasses() {
        val index = TranscriptIndex {}
        for (record in listOf(id, UUID(1, 1))) {
            index.add(record, LocalTranscript(model, listOf(
                TranscriptSegment(0, 9, "акт", "speaker-1"),
                TranscriptSegment(10, 19, "акты", "speaker-1"),
                TranscriptSegment(20, 29, "активы", "speaker-2"),
                TranscriptSegment(30, 39, "актирование")
            ))) { false }
        }
        val form = ArchiveSearchInput("акт", speaker = 1, wordPrefixes = true)
        val matches = index.search(form.query, filter = form.filter(setOf(id)))
        assertEquals(listOf(0L, 10L), matches.map { it.startMs })
        assertTrue(matches.all { it.recordingId == id })
        assertEquals(30L, index.search("акт", filter = form.copy(speaker = -1).filter(setOf(id))).single().startMs)
        assertTrue(index.search("акт", filter = form.filter(emptySet())).isEmpty())
    }

    @Test fun accept32DistinctPrefixesAndRejectInvalidModesOrQueries() {
        val words = List(33) { "t" + it.toString().padStart(2, '0') }
        val index = build(words.joinToString(" ") { it + "test" }, words.take(31).joinToString(" ") { it + "text" })
        assertEquals(0L, index.search(words.take(32).joinToString(" "), filter = prefix).single().startMs)
        assertTrue(index.search(words.joinToString(" "), filter = prefix).isEmpty())
        assertTrue(index.search("... !", filter = prefix).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { prefix.copy(phraseOnly = true) }
        assertThrows(IllegalArgumentException::class.java) { ArchiveSearchInput("a", phraseOnly = true, wordPrefixes = true) }
    }

    @Test fun cancellationAndRevocationDuringDictionaryAndPostingScan() {
        var authorized = true
        val index = build(*Array(2000) { "проект$it договор" }) {
            if (!authorized) throw SecurityException("locked")
        }
        for (query in listOf("отсутствует", "про", "дог")) {
            var checks = 0
            assertThrows(CancellationException::class.java) {
                index.search(query, 1, prefix, cancelled = { ++checks == 6 })
            }
        }
        assertEquals(1, index.search("про", 1, prefix).size)
        var checks = 0
        assertThrows(SecurityException::class.java) {
            index.search("дог", 1, prefix, cancelled = { if (++checks == 4) authorized = false; false })
        }
    }

    @Test fun independentScanAgreesWithIndexForMixedVocabularyAndLimits() {
        val random = Random(143)
        val vocab = listOf("еж", "ежик", "ель", "ельник", "дом", "договор", "дорога", "да", "42", "420", "a", "ab")
        val rows = List(900) { List(random.nextInt(1, 10)) { vocab.random(random) } }
        val index = build(*rows.map { it.joinToString(" ") }.toTypedArray())
        for (query in listOf("д", "до до", "до дом", "е еж", "е ель еже", "ель еж", "42 д", "д a д", "4 д а", "дог дор")) {
            val terms = query.split(' ')
            val expected = rows.mapIndexedNotNull { i, tokens ->
                when {
                    tokens.windowed(terms.size).any { it == terms } -> i to 0
                    tokens.containsAll(terms) -> i to 1
                    terms.all { term -> tokens.any { it.startsWith(term) } } -> i to 2
                    else -> null
                }
            }.sortedBy { it.second }.map { it.first * 10L }
            for (limit in listOf(1, 17, 200)) {
                assertEquals(query, expected.take(limit), index.search(query, limit, prefix).map { it.startMs })
            }
        }
    }
}
