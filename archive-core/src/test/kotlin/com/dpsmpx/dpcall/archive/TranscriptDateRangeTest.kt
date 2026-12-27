// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class TranscriptDateRangeTest {
    private val model = AsrModel("fixture", "1", "test", "test", "a".repeat(64), 1)
    private val day = LocalDate.of(2024, 2, 29)
    private val start = ms("2024-02-29T00:00:00Z")
    private val end = ms("2024-03-01T00:00:00Z")
    private val form = ArchiveSearchInput("оплата", dateRange = TranscriptDateRange(day, day))
    private fun ms(value: String) = Instant.parse(value).toEpochMilli()

    private fun TranscriptIndex.put(n: Int, modified: Long?, imported: Long = start,
                                    line: String = "оплата", speaker: String? = null, count: Int = 1) {
        val record = ArchiveRecording(UUID(0, n.toLong()), "$n.wav", 1, "b".repeat(64), imported, modified)
        add(record, LocalTranscript(model, List(count) { i ->
            TranscriptSegment(10L * i, 10L * i + 9, line, speaker)
        })) { false }
    }

    private fun TranscriptIndex.ids(input: ArchiveSearchInput, limit: Int = 50, zone: ZoneId = ZoneOffset.UTC) =
        search(input.query, limit, input.filter(null, zone)).map { it.recordingId.leastSignificantBits }

    @Test fun includesFirstAndLastMillisecondAndUsesImportOnlyWhenFileTimeMissing() {
        val index = TranscriptIndex {}
        index.put(1, start - 1)
        index.put(2, start, imported = end)
        index.put(3, end - 1)
        index.put(4, end)
        index.put(5, null, imported = start + 1)
        index.put(6, null, imported = end)
        assertEquals(listOf(2L, 3L, 5L), index.ids(form))
        assertEquals(listOf(3L, 5L, 2L), index.ids(form.copy(sort = TranscriptSort.NEWEST)))
        assertEquals(listOf(2L, 5L, 3L), index.ids(form.copy(sort = TranscriptSort.OLDEST)))
        assertEquals(listOf(1L, 2L, 3L, 5L), index.ids(form.copy(dateRange = TranscriptDateRange(through = day))))
        assertEquals(listOf(2L, 3L, 4L, 5L, 6L), index.ids(form.copy(dateRange = TranscriptDateRange(from = day))))
        assertEquals(6, index.ids(form.copy(dateRange = TranscriptDateRange())).size)
    }

    @Test fun localDayLengthFollowsBothDstTransitionsAndSkippedDay() {
        val berlin = ZoneId.of("Europe/Berlin")
        fun bounds(date: String, zone: ZoneId): LongRange {
            val value = LocalDate.parse(date)
            return requireNotNull(TranscriptDateRange(value, value).windowMs(zone))
        }
        assertEquals(ms("2024-03-30T23:00:00Z") until ms("2024-03-31T22:00:00Z"), bounds("2024-03-31", berlin))
        assertEquals(ms("2024-10-26T22:00:00Z") until ms("2024-10-27T23:00:00Z"), bounds("2024-10-27", berlin))
        assertTrue(bounds("2011-12-30", ZoneId.of("Pacific/Apia")).isEmpty())
    }

    @Test fun sameIndexReevaluatesCalendarDatesInTheRequestedZone() {
        val index = TranscriptIndex {}
        index.put(1, ms("2024-02-28T18:15:00Z"))
        index.put(2, ms("2024-02-29T18:15:00Z"))
        assertEquals(listOf(1L), index.ids(form, zone = ZoneId.of("Asia/Kathmandu")))
        assertEquals(listOf(2L), index.ids(form))
        assertEquals(listOf(1L, 2L), index.ids(form.copy(dateRange = TranscriptDateRange(day.minusDays(1), day))))
    }

    @Test fun datesApplyBeforeLimitsAcrossAllMatchModesAndOrders() {
        val index = TranscriptIndex {}
        index.put(1, start - 1, line = "срок оплаты", count = 250)
        index.put(2, end, line = "срок оплаты", count = 250)
        index.put(3, start + 1, line = "срок оплаты")
        index.put(4, start + 2, line = "оплаты срок")
        index.put(5, start + 3, line = "сроки оплаты")
        index.put(6, start + 4, line = "срок аплато")
        val input = form.copy(query = "срок оплаты")
        val cases = listOf(input to listOf(3L, 4L), input.copy(phraseOnly = true) to listOf(3L),
            input.copy(wordPrefixes = true) to listOf(3L, 4L, 5L), input.copy(fuzzyEdits = 1) to listOf(3L, 4L, 5L),
            input.copy(fuzzyEdits = 2) to listOf(3L, 4L, 5L, 6L))
        for ((request, rows) in cases) for (order in TranscriptSort.entries) {
            val expected = if (order == TranscriptSort.NEWEST) rows.reversed() else rows
            assertEquals(expected, index.ids(request.copy(sort = order)))
            assertEquals(expected.take(1), index.ids(request.copy(sort = order), 1))
        }
    }

    @Test fun filteredExactPageDoesNotBlockInRangePrefixOrTypo() {
        val index = TranscriptIndex {}
        index.put(1, end, count = 250)
        index.put(2, start, line = "оплатами")
        index.put(3, start, line = "оплта")
        assertTrue(index.ids(form).isEmpty())
        assertEquals(listOf(2L), index.ids(form.copy(wordPrefixes = true), 1))
        assertEquals(listOf(3L), index.ids(form.copy(fuzzyEdits = 1), 1))
    }

    @Test fun recordingAndSpeakerRestrictionsIntersectWithDates() {
        val index = TranscriptIndex {}
        index.put(1, start, speaker = "speaker-1")
        index.put(2, start, speaker = "speaker-1")
        index.put(3, start)
        index.put(4, end, speaker = "speaker-1")
        val ids = setOf(UUID(0, 2), UUID(0, 3), UUID(0, 4))
        for ((speaker, expected) in listOf(1 to 2L, -1 to 3L)) {
            val filter = form.copy(speaker = speaker).filter(ids, ZoneOffset.UTC)
            assertEquals(expected, index.search(form.query, filter = filter).single().recordingId.leastSignificantBits)
        }
    }

    @Test fun excludedRowsStillCheckCancellationAndRevocation() {
        var allowed = true
        val index = TranscriptIndex { if (!allowed) throw SecurityException("locked") }
        index.put(1, end, count = 2000)
        val filter = form.filter(null, ZoneOffset.UTC)
        var calls = 0
        assertThrows(CancellationException::class.java) { index.search(form.query, 1, filter) { ++calls == 5 } }
        calls = 0
        assertThrows(SecurityException::class.java) {
            index.search(form.query, 1, filter) { if (++calls == 5) allowed = false; false }
        }
    }

    @Test fun invalidDatesCannotEnterAQueryAndOpenBoundsDoNotOverflow() {
        assertThrows(IllegalArgumentException::class.java) { TranscriptDateRange(day, day.minusDays(1)) }
        assertThrows(IllegalArgumentException::class.java) { TranscriptDateRange(from = LocalDate.MIN) }
        assertThrows(IllegalArgumentException::class.java) { TranscriptDateRange(through = LocalDate.MAX) }
        assertNull(TranscriptDateRange().windowMs(ZoneOffset.UTC))
        val last = TranscriptDateRange(through = LocalDate.of(9999, 12, 31))
        assertEquals(Long.MIN_VALUE..ms("9999-12-31T23:59:59.999Z"), last.windowMs(ZoneOffset.UTC))
        assertEquals(start..Long.MAX_VALUE, TranscriptDateRange(day).windowMs(ZoneOffset.UTC))
    }
}
