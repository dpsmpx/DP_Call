// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class TranscriptFuzzyTest {
    private val id = UUID(1, 0)
    private val model = AsrModel("fixture", "1", "test", "test", "a".repeat(64), 1)
    private val one = TranscriptSearchFilter(fuzzyEdits = 1)
    private val two = TranscriptSearchFilter(fuzzyEdits = 2)

    private fun build(vararg lines: String, guard: () -> Unit = {}) =
        TranscriptIndex(guard).apply {
            add(id, LocalTranscript(model, lines.mapIndexed { i, line ->
                TranscriptSegment(i * 10L, i * 10L + 9, line)
            })) { false }
        }

    @Test fun exactPhraseThenWholeWordsThenOneAndTwoEdits() {
        val lines = listOf("аплата завтро", "оплаха зевтро", "завтра оплата", "оплата завтра", "оплта завтра")
        val index = build(*lines.toTypedArray())
        val query = "оплата завтра"
        val expected = listOf(lines[3], lines[2], lines[0], lines[4], lines[1])
        for (limit in 1..6) assertEquals(expected.take(limit), index.search(query, limit, two).map { it.text })
        assertEquals(expected.take(4), index.search(query, filter = one).map { it.text })
        assertEquals(expected.take(2), index.search(query).map { it.text })
    }

    @Test fun insertionDeletionSubstitutionAndNormalization() {
        val index = build("СЧЁТ", "счетт", "счет", "сет", "свет", "счётчик", "счте")
        assertEquals(listOf(0L,20L,10L,30L,40L), index.search("сЧет", filter = two).map { it.startMs })
        val long = build("догоовр", "дгвр", "договор")
        assertEquals(listOf("договор", "догоовр"), long.search("договор", filter = two).map { it.text })
    }

    @Test fun numbersShortTermsMixedTokensAndLongTermsAreExact() {
        for (term in listOf("дом", "12345678", "order123", "е".repeat(49))) {
            val index = build("$term завтро", "${term.dropLast(1)}x завтра", "$term завтра")
            assertEquals(listOf(20L, 0L), index.search("$term завтра", filter = two).map { it.startMs })
        }
        assertTrue(build("оплат1").search("оплата", filter = two).isEmpty())
    }

    @Test fun noCrossSegmentOrCrossRecordingMatchesAndSpeakerFiltersStillApply() {
        val index = build("оплата", "завтро", "сроки завтра")
        val other = UUID(1, 2)
        index.add(other, LocalTranscript(model, listOf(
            TranscriptSegment(0, 9, "оплата завтро", "speaker-1"),
            TranscriptSegment(10, 19, "оплата завтро", "speaker-2")
        ))) { false }
        val form = ArchiveSearchInput("оплата завтра", speaker = 2, fuzzyEdits = 1)
        assertTrue(index.search(form.query, filter = form.filter(setOf(id))).isEmpty())
        assertEquals("speaker-2", index.search(form.query, filter = form.filter(null)).single().speaker)
        assertTrue(index.search(form.query, filter = form.copy(speaker = -1).filter(null)).isEmpty())
    }

    @Test fun all32TermsAndOverlappingMatchesUseEachRowOnce() {
        val terms = List(32) { "проект" + ('а' + it) }
        val index = build("проект", "проект проект", "проект проектя")
        assertEquals(3, index.search(terms.joinToString(" "), filter = one).size)
        assertTrue(index.search(terms.joinToString(" ") + " срок", filter = two).isEmpty())
        assertEquals(3, index.search("проекта проекта проект", filter = one).size)
    }

    @Test fun rejectsInvalidModesAndLimits() {
        for (edits in listOf(-1, 3)) {
            assertThrows(IllegalArgumentException::class.java) { TranscriptSearchFilter(fuzzyEdits = edits) }
            assertThrows(IllegalArgumentException::class.java) { ArchiveSearchInput(fuzzyEdits = edits) }
        }
        assertThrows(IllegalArgumentException::class.java) { one.copy(phraseOnly = true) }
        assertThrows(IllegalArgumentException::class.java) { two.copy(wordPrefixes = true) }
        assertThrows(IllegalArgumentException::class.java) { ArchiveSearchInput(wordPrefixes = true, fuzzyEdits = 1) }
        assertThrows(IllegalArgumentException::class.java) { ArchiveSearchInput(phraseOnly = true, fuzzyEdits = 2) }
    }

    @Test fun cancelAndRevokeDuringExpansion() {
        var authorized = true
        val index = build(*Array(1500) { "оплата номер$it" }) { if (!authorized) throw SecurityException() }
        var checks = 0
        assertThrows(CancellationException::class.java) {
            index.search("оплота", filter = two, cancelled = { ++checks == 6 })
        }
        assertEquals(50, index.search("оплота", filter = one).size)
        checks = 0
        assertThrows(SecurityException::class.java) {
            index.search("оплота", filter = two, cancelled = { if (++checks == 12) authorized = false; false })
        }
        index.close()
        assertThrows(IllegalStateException::class.java) { index.search("оплота", filter = one) }
    }

    @Test fun boundedDistanceAgreesWithIndependentDynamicProgramming() {
        fun reference(a: String, b: String): Int {
            val d = Array(a.length + 1) { IntArray(b.length + 1) }
            for (i in 0..a.length) d[i][0] = i
            for (j in 0..b.length) d[0][j] = j
            for (i in a.indices) for (j in b.indices) {
                d[i+1][j+1] = minOf(d[i][j+1] + 1, d[i+1][j] + 1,
                    d[i][j] + if (a[i] == b[j]) 0 else 1)
            }
            return d[a.length][b.length]
        }
        val words = (1..255).map { it.toString(2).drop(1) }
        for (a in words) for (b in words) {
            val exact = reference(a, b)
            for (edits in 1..2) assertEquals("$a/$b", if (exact <= edits) exact else 3,
                TranscriptFuzzy.distance(a, b, edits))
        }
    }
}
