// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import com.dpsmpx.dpcall.archive.TranscriptSegment
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class PhraseWindowTest {
    private fun packet(frames: Int, channels: Int = 1): ByteBuffer =
        ByteBuffer.allocate(8 + frames * channels * 2).apply { position(8) }

    @Test fun wholePrerollAndBothEdgesOfStereoPacketAreExcluded() {
        val window = PhraseWindow(3600001L, 3600003L)
        val before = packet(441, 2)
        window.trim(before, 44100, 2, 3599990000L)
        assertFalse(before.hasRemaining())
        val frame = packet(500, 2)
        window.trim(frame, 44100, 2, 3600000000L)
        assertEquals(8 + 45 * 4, frame.position())
        assertEquals(8 + 133 * 4, frame.limit())
        assertTrue(window.complete)
        assertThrows(IllegalStateException::class.java) { window.trim(frame, 44100, 2, 3600000000L) }
    }

    @Test fun eachFrameEmittedOnceAcrossOverlappingPackets() {
        val window = PhraseWindow(5, 23)
        var frames = 0
        for (start in listOf(0L, 9000L, 18000L)) {
            val packet = packet(160)
            window.trim(packet, 16000, 1, start)
            frames += packet.remaining() / 2
        }
        assertTrue(window.complete)
        assertEquals(18 * 16, frames)
    }

    @Test fun invalidOrExcessiveRequestsNeverStart() {
        assertTrue(PhraseWindow.supported(TranscriptSegment(1, 120001, "A")))
        assertFalse(PhraseWindow.supported(TranscriptSegment(1, 120002, "A")))
        assertFalse(PhraseWindow.supported(TranscriptSegment(2, 2, "A")))
        assertFalse(PhraseWindow.supported(TranscriptSegment(Long.MAX_VALUE - 1, Long.MAX_VALUE, "A")))
        assertThrows(IllegalArgumentException::class.java) { PhraseWindow(-1, 1) }
        assertThrows(IllegalArgumentException::class.java) { PhraseWindow(19, 18) }
    }

    @Test fun discontinuityAndTruncationCannotLookComplete() {
        val window = PhraseWindow(4000, 5000)
        assertThrows(IllegalArgumentException::class.java) { window.trim(packet(1), 16000, 1, 0) }
        window.trim(packet(160), 16000, 1, 4000000)
        assertFalse(window.complete)
        assertThrows(IllegalArgumentException::class.java) { window.trim(packet(160), 16000, 1, 4000000) }
        assertThrows(IllegalArgumentException::class.java) { window.trim(packet(1), 16000, 1, 4030000) }
        assertThrows(IllegalArgumentException::class.java) { window.trim(packet(1), 8000, 1, 4010000) }
        assertThrows(IllegalArgumentException::class.java) { window.trim(packet(1), 16000, 2, 4010000) }
        assertFalse(window.complete)
    }
}
