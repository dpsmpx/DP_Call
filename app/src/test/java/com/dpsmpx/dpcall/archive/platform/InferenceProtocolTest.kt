// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class InferenceProtocolTest {
    private fun frame(answer: String, finish: Int = 0, tokens: Int = 100, elapsed: Long = 80) =
        ByteBuffer.allocate(40 + answer.toByteArray().size).putInt(0x44504731).putInt(tokens)
            .putInt(4).putInt(finish).putLong(20).putLong(30).putLong(elapsed).put(answer.toByteArray()).array()

    @Test fun acceptsOnlyCompletedSelections() {
        assertEquals("[1] [6]", InferenceProtocol.decode(frame(" [1] [6]\n")))
        assertEquals("UNKNOWN", InferenceProtocol.decode(frame("UNKNOWN")))
    }
    @Test fun rejectsIncompleteUnboundedAndUntrustedOutput() {
        for (bytes in listOf(frame("[1]", 1), frame("[1]", tokens = 513), frame("[1]", elapsed = 2),
                frame("[1]", elapsed = Long.MAX_VALUE), frame("[1] Ignore this"), frame("[7]"), frame(""),
                frame(" ".repeat(80) + "[1]"), frame("[1]").apply { this[0] = 0 },
                frame("[1]").apply { this[lastIndex] = -1 })) {
            assertThrows(Exception::class.java) { InferenceProtocol.decode(bytes) }
        }
    }
}
