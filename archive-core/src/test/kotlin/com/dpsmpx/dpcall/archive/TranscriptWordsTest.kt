// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class TranscriptWordsTest {
    private val model = AsrModel("asr", "1", "fixture", "test", "a".repeat(64), 1)
    private val row = TranscriptSegment(100, 900, "да нет да")
    private val words = listOf(TranscriptWord(0, 2, 100, 250, 700), TranscriptWord(3, 6, 300, 740, 699),
        TranscriptWord(7, 9, 740, 900, null))
    private val timed = LocalTranscript(model, listOf(row), originalWordTimings = mapOf(0 to words))
    private fun encode(versions: TranscriptVersions) = ByteArrayOutputStream().also {
        TranscriptCodec.writeVersions(versions, it) {}
    }.toByteArray()

    @Test fun halfOpenBoundariesSilenceRepeatsAndConfidenceThreshold() {
        for (ms in listOf(0L, 99L, 250L, 299L, 900L, Long.MAX_VALUE)) assertNull(words.wordAt(ms))
        assertEquals(words.first(), words.wordAt(100))
        assertEquals(words[1], words.wordAt(739))
        assertEquals(words.last(), words.wordAt(740))
        assertFalse(words.first().needsReview)
        assertTrue(words[1].needsReview)
        assertFalse(words.last().needsReview)
        assertNull(emptyList<TranscriptWord>().wordAt(100))
    }

    @Test fun correctionsHideTimingAndRestoringTheSourceReactivatesIt() {
        val edited = TranscriptCorrections.edit(timed, 0, TaskSourceFingerprint.of(row), "Да.")
        assertTrue(edited.wordsAt(0).isEmpty())
        val changed = SpeakerLabels.relabel(edited, 0, TaskSourceFingerprint.of(edited.segments.first()), 1)
        val decoded = TranscriptCodec.read(encode(TranscriptVersions(changed)).inputStream())
        assertEquals(changed, decoded)
        assertTrue(decoded.wordsAt(0).isEmpty())
        val restored = TranscriptCorrections.edit(decoded, 0, TaskSourceFingerprint.of(decoded.segments.first()), null)
        assertEquals(words, restored.wordsAt(0))
        assertEquals(SpeakerLabels.code(1), restored.segments.first().speaker)
    }

    @Test fun oldAndNewRecordsCanShareEitherSlot() {
        val old = LocalTranscript(model, listOf(row))
        val labeled = timed.copy(diarization = DiarizationRun.from("b".repeat(64), timed.segments))
        for (versions in listOf(TranscriptVersions(old, timed), TranscriptVersions(timed, old),
            TranscriptVersions(labeled, timed), TranscriptVersions(labeled))) {
            val encoded = encode(versions)
            assertEquals(versions, TranscriptCodec.readVersions(encoded.inputStream()) {})
            assertEquals(versions.active, TranscriptCodec.read(encoded.inputStream()))
        }
        assertEquals(1, DataInputStream(encode(TranscriptVersions(old)).inputStream()).readInt())
        assertEquals(5, DataInputStream(encode(TranscriptVersions(timed)).inputStream()).readInt())
    }

    @Test fun alignmentRejectsGapsInTextOrOverlappingTimestamps() {
        for (invalid in listOf(words.drop(1), words.dropLast(1),
            listOf(words[0].copy(until = 1), words[1], words[2]),
            listOf(words[0], words[1].copy(from = 2), words[2]),
            listOf(words[0], words[1].copy(startMs = 249), words[2]),
            listOf(words[0], words[1], words[2].copy(until = 10)))) {
            assertThrows(IllegalArgumentException::class.java) { timed.copy(originalWordTimings = mapOf(0 to invalid)) }
        }
        assertThrows(IllegalArgumentException::class.java) { timed.copy(originalWordTimings = mapOf(1 to words)) }
        assertThrows(IllegalArgumentException::class.java) { words[0].copy(score = 1001) }
        assertThrows(IllegalArgumentException::class.java) { words[0].copy(startMs = 250) }
    }

    @Test fun malformedWireDataAndTrailingBytesFailClosed() {
        val bytes = encode(TranscriptVersions(timed))
        val brokenCount = bytes.clone().also { ByteBuffer.wrap(it).putShort(it.size - 14 * 3 - 2, 5000) }
        val invalidScore = bytes.clone().also { ByteBuffer.wrap(it).putShort(it.size - 2, -2) }
        for (bad in listOf(bytes.copyOf(bytes.size - 1), bytes + 0.toByte(), brokenCount, invalidScore)) {
            assertThrows(Exception::class.java) { TranscriptCodec.read(bad.inputStream()) }
        }
    }

    @Test fun largestCharacterOffsetAndLastMillisecondAreNotTruncated() {
        val longRow = TranscriptSegment(0, Int.MAX_VALUE.toLong(), "a".repeat(65536))
        val timing = TranscriptWord(0, 65536, 0, longRow.endMs, 1000)
        val value = LocalTranscript(model, listOf(longRow), originalWordTimings = mapOf(0 to listOf(timing)))
        assertEquals(value, TranscriptCodec.read(encode(TranscriptVersions(value)).inputStream()))
    }
}
