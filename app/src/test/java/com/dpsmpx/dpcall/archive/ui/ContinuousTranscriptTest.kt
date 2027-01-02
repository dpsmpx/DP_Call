// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import org.junit.Assert.*
import org.junit.Test

class ContinuousTranscriptTest {
    private val model = AsrModel("asr", "1", "fixture", "test", "a".repeat(64), 1)

    @Test fun splitAtSpeakerAndLongPauseButKeepOverlappingSpeechInOrder() {
        val rows = listOf(
            TranscriptSegment(0, 1000, "один"),
            TranscriptSegment(900, 1100, "два"),
            TranscriptSegment(3099, 4000, "три"),
            TranscriptSegment(6000, 7000, "четыре"),
            TranscriptSegment(7000, 7500, "пять", SpeakerLabels.code(1)),
            TranscriptSegment(7500, 8000, "шесть", SpeakerLabels.code(2))
        )
        val blocks = TranscriptParagraphs(rows)
        assertEquals(4, blocks.size)
        assertEquals(0..2, blocks[0])
        assertEquals(3..3, blocks[1])
        assertEquals(4..4, blocks[2])
        assertEquals(5..5, blocks[3])
        rows.indices.forEach { assertTrue(it in blocks[blocks.containing(it)]) }
    }

    @Test fun boundedParagraphsCoverEveryRowOfLongTranscript() {
        val rows = List(200_000) { TranscriptSegment(it.toLong(), it + 1L, "да") }
        var checks = 0
        val blocks = TranscriptParagraphs(rows) { checks++ }
        assertTrue(checks > 700)
        assertEquals(25000, blocks.size)
        assertEquals(199992..199999, blocks[blocks.containing(199999)])
        val full = TranscriptSegment(0, 1, "я".repeat(898))
        val one = TranscriptSegment(0, 1, "а")
        val split = TranscriptParagraphs(listOf(full, one, one, full.copy(text = "б".repeat(1000))))
        assertEquals(0..1, split[0])
        assertEquals(2..2, split[1])
        assertEquals(3..3, split[2])
    }

    @Test fun offsetsUseUtf16AndCorrectedTextSeeksToItsOwnPassage() {
        val row = TranscriptSegment(1000, 1900, "да точно")
        val transcript = LocalTranscript(model, listOf(TranscriptSegment(0, 500, "📞"), row),
            originalWordTimings = mapOf(1 to listOf(TranscriptWord(0, 2, 1000, 1200, 600),
                TranscriptWord(3, 8, 1500, 1900, 400))))
        val block = TranscriptParagraph(transcript, 0..1)
        assertEquals("📞 да точно", block.text)
        assertEquals(3, block.offset(1))
        assertEquals(0L, block.seekAt(0))
        assertNull(block.seekAt(2))
        assertEquals(1000L, block.seekAt(4))
        assertNull(block.seekAt(5))
        assertEquals(1500L, block.seekAt(6))
        assertEquals(1500L, block.seekAt(block.text.lastIndex))
        assertNull(block.seekAt(block.text.length))
        val edit = TranscriptCorrections.edit(transcript, 1, TaskSourceFingerprint.of(row), "не точно")
        assertEquals(1000L, TranscriptParagraph(edit, 0..1).seekAt(7))
    }
}
