// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import java.util.concurrent.CancellationException
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class TranscriptHighlightsTest {
    private fun marked(text: String, input: ArchiveSearchInput): List<String> {
        val ranges = TranscriptHighlights(input).ranges(text)
        assertTrue(ranges.zipWithNext().all { (a, b) -> a.last < b.first })
        return ranges.map { text.substring(it) }
    }

    @Test fun wholeWordsPreserveOriginalSpellingAndBoundaries() {
        val text = "📞 СЧЁТ, подсчёт. 2026–20260, счёт! Счет."
        assertEquals(listOf("СЧЁТ", "2026", "счёт", "Счет"), marked(text, ArchiveSearchInput("счет 2026")))
    }

    @Test fun exactPhraseSkipsIsolatedWordsAndFindsOverlaps() {
        val input = ArchiveSearchInput("раз два раз", phraseOnly = true)
        val text = "раз три два. РАЗ — два\nраз, ДВА раз! раз"
        assertEquals(listOf("РАЗ", "два", "раз", "ДВА", "раз"), marked(text, input))
        assertTrue(marked("раз три два раз", input).isEmpty())
    }

    @Test fun prefixColorsOnlyLongestMatchedPartOfEachWord() {
        val text = "Договорённость до дороги преддоговор 2026"
        val input = ArchiveSearchInput("до дог договор 202", wordPrefixes = true)
        assertEquals(listOf("Договор", "до", "до", "202"), marked(text, input))
    }

    @Test fun fuzzyUsesTheSameBudgetAndKeepsNumbersAndCodesExact() {
        val text = "Оплата оплта ОПЛАТО аплато 2026 2025 2abc 2abd дом том"
        val input = ArchiveSearchInput("оплата 2026 2abc дом", fuzzyEdits = 1)
        assertEquals(listOf("Оплата", "оплта", "ОПЛАТО", "2026", "2abc", "дом"), marked(text, input))
        assertEquals(listOf("Оплата", "оплта", "ОПЛАТО", "аплато", "2026", "2abc", "дом"),
            marked(text, input.copy(fuzzyEdits = 2)))
    }

    @Test fun expandedLowercaseAndSupplementaryLettersKeepSourceOffsets() {
        val text = "İ 𐐀𐐁 🕘 Счёт İ"
        assertEquals(listOf("İ", "𐐀𐐁", "Счёт", "İ"), marked(text, ArchiveSearchInput("i 𐐀𐐁 счет")))
        assertEquals(listOf("𐐀", "Сч"), marked(text, ArchiveSearchInput("𐐀 сч", wordPrefixes = true)))
    }

    @Test fun malformedOrUnsupportedQueryCannotHighlightPartialResults() {
        assertTrue(marked("дом", ArchiveSearchInput("... ", phraseOnly = true)).isEmpty())
        assertTrue(marked("дом", ArchiveSearchInput("дом " + (1..32).joinToString(" "))).isEmpty())
    }

    @Test fun frequentWordsBoundStyleCountAndLongPhrasesCanStillMatch() {
        val phrase = List(256) { "a" }.joinToString(" ")
        val input = ArchiveSearchInput(phrase, phraseOnly = true)
        val ranges = TranscriptHighlights(input).ranges("b ".repeat(1200) + "a ".repeat(5000))
        assertEquals(TranscriptHighlights.MAX_SPANS, ranges.size)
        assertEquals(2400..2400, ranges.first())
        assertEquals(2910..2910, ranges.last())
    }

    @Test fun cancellationInterruptsTokenAndOffsetPasses() {
        val highlights = TranscriptHighlights(ArchiveSearchInput("слово"))
        for (text in listOf("нет ".repeat(500), "İ".repeat(900))) {
            var checks = 0
            assertThrows(CancellationException::class.java) {
                highlights.ranges(text) { if (++checks == 4) throw CancellationException() }
            }
        }
    }

    @Test fun phraseRangesAgreeWithIndependentSlidingWindow() {
        val random = Random(146)
        repeat(150) {
            val words = List(80) { if (random.nextBoolean()) "а" else "б" }
            val query = List(random.nextInt(1, 10)) { if (random.nextBoolean()) "а" else "б" }
            val expected = words.windowed(query.size).flatMapIndexed { i, part ->
                if (part == query) (i until i + query.size).toList() else emptyList()
            }.distinct().map { it * 2..it * 2 }
            val input = ArchiveSearchInput(query.joinToString(" "), phraseOnly = true)
            assertEquals(expected, TranscriptHighlights(input).ranges(words.joinToString(" ")))
        }
    }

    @Test fun highlightingDoesNotChangeRankOrSourceNavigation() {
        val model = AsrModel("fixture", "1", "test", "test", "a".repeat(64), 1)
        val lines = listOf("оплота завтра", "завтра оплата", "Оплата завтра")
        val transcript = LocalTranscript(model, lines.mapIndexed { i, text -> TranscriptSegment(i * 10L, i * 10L + 9, text) })
        val index = TranscriptIndex {}
        index.add(UUID(1, 2), transcript) { false }
        val input = ArchiveSearchInput("оплата завтра", fuzzyEdits = 1)
        val hits = index.search(input.query, filter = input.filter(null))
        assertEquals(listOf(2, 1, 0), hits.map { hit ->
            assertEquals(2, marked(hit.text, input).size)
            ArchiveSearchNavigation.exactIndex(hit, transcript)
        })
        assertEquals(hits, index.search(input.query, filter = input.filter(null)))
        index.close()
    }
}
