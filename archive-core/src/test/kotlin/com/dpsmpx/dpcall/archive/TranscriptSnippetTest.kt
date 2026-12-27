// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class TranscriptSnippetTest {
    private val gap = "слово ".repeat(80)
    private fun snippet(source: String, input: ArchiveSearchInput): TranscriptSnippet =
        TranscriptSnippet.create(source, TranscriptHighlights(input).ranges(source))
    private fun TranscriptSnippet.marked() = spans.map { text.substring(it) }

    @Test fun shortSegmentsStayIntactThroughTheLimit() {
        for (size in listOf(0, 1, TranscriptSnippet.MAX_LENGTH)) {
            val source = "я".repeat(size)
            val result = TranscriptSnippet.create(source, emptyList())
            assertEquals(source, result.text)
            assertEquals(listOf(source.indices), result.sourceRanges)
        }
    }

    @Test fun closePhrasePreservesSpellingAndPunctuation() {
        val phrase = "СЧЁТ — Оплата, счёт!"
        val result = snippet("Оплата $gap$phrase $gap", ArchiveSearchInput("счет оплата счет", phraseOnly = true))
        assertEquals(1, result.sourceRanges.size)
        assertTrue(result.text.contains(phrase))
        assertTrue(result.text.startsWith("… слово "))
        assertTrue(result.text.endsWith(" слово …"))
        assertEquals(listOf("СЧЁТ", "Оплата", "счёт"), result.marked())
    }

    @Test fun distantWordsAtBothEndsAndInTheMiddleKeepTheirPrefixMarks() {
        val source = "Срок $gap Оплата $gap Завтра"
        val result = snippet(source, ArchiveSearchInput("сро опла зав", wordPrefixes = true))
        assertEquals(3, result.sourceRanges.size)
        assertTrue(result.text.startsWith("Срок "))
        assertTrue(result.text.endsWith(" Завтра"))
        assertEquals(listOf("Сро", "Опла", "Зав"), result.marked())
        assertEquals(result.sourceRanges.joinToString(" … ") { source.substring(it) }, result.text)
    }

    @Test fun twoDistantFuzzyMatchesRetainOriginalOffsetsAfterCaseExpansion() {
        val source = "İ $gap Оплта $gap ОПЛАТО $gap"
        val result = snippet(source, ArchiveSearchInput("оплата", fuzzyEdits = 1))
        assertEquals(2, result.sourceRanges.size)
        assertEquals(listOf("Оплта", "ОПЛАТО"), result.marked())
        assertTrue(source.indexOf("Оплта") in result.sourceRanges.first())
        assertTrue(source.indexOf("ОПЛАТО") in result.sourceRanges.last())
    }

    @Test fun missingMarksGiveBoundedUnmarkedBeginning() {
        val result = snippet(gap, ArchiveSearchInput("другой"))
        assertTrue(result.text.endsWith(" …"))
        assertTrue(gap.startsWith(result.text.removeSuffix(" …")))
        assertTrue(result.spans.isEmpty())
        assertTrue(result.text.length <= TranscriptSnippet.MAX_LENGTH)
    }

    @Test fun veryLongMarkedWordIsClippedWithoutColoringEllipses() {
        val source = "𐐀".repeat(300)
        val result = TranscriptSnippet.create(source, listOf(source.indices))
        assertTrue(result.text.length <= TranscriptSnippet.MAX_LENGTH)
        assertEquals("… " + result.marked().single() + " …", result.text)
        assertEquals(result.text, result.text.toByteArray().decodeToString())
    }

    @Test fun noSpaceCutsRespectSurrogatePairsAndCombiningMarks() {
        for (before in 100..105) {
            val source = "📞а́".repeat(before) + "дом" + "а́📞".repeat(110)
            val start = source.indexOf("дом")
            val result = TranscriptSnippet.create(source, listOf(start..start + 2))
            val range = result.sourceRanges.single()
            assertNotEquals('́', source[range.first])
            assertNotEquals('́', source[range.last + 1])
            assertEquals(result.text, result.text.toByteArray().decodeToString())
            assertEquals(listOf("дом"), result.marked())
        }
    }

    @Test fun denseMatchesRemainBoundedAndNeverMarkGaps() {
        val source = "я ".repeat(16000)
        val result = snippet(source, ArchiveSearchInput("я"))
        assertTrue(result.text.length <= TranscriptSnippet.MAX_LENGTH)
        assertTrue(result.spans.size in 1..TranscriptHighlights.MAX_SPANS)
        assertTrue(result.marked().all { it == "я" })
        // Visible occurrences beyond the highlight cap must stay unmarked.
        assertTrue(result.text.count { it == 'я' } > result.marked().size)
        assertEquals(result.sourceRanges.sumOf { range ->
            range.count { it < TranscriptHighlights.MAX_SPANS * 2 && source[it] == 'я' }
        }, result.marked().size)
    }

    @Test fun randomizedWindowsPreserveEveryVisibleMarkInSourceOrder() {
        val random = Random(147)
        repeat(500) {
            val source = buildString {
                repeat(random.nextInt(1, 150)) {
                    append(".".repeat(random.nextInt(100)))
                    append("X")
                }
                append(".".repeat(281))
            }
            val matches = source.indices.filter { source[it] == 'X' }.map { it..it }
            val result = TranscriptSnippet.create(source, matches)
            assertTrue(result.text.length <= TranscriptSnippet.MAX_LENGTH)
            assertTrue(result.sourceRanges.size in 1..3)
            assertTrue(result.sourceRanges.zipWithNext().all { (a, b) -> a.last + 1 < b.first })
            assertTrue(matches.first().first in result.sourceRanges.first())
            assertTrue(matches.last().last in result.sourceRanges.last())
            assertEquals(result.text.indices.filter { result.text[it] == 'X' }, result.spans.map { it.single() })
        }
    }
}
