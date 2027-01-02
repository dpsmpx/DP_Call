// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.platform

import org.junit.Assert.*
import org.junit.Test

class VoskResultParserTest {
    @Test fun timedUtterance() {
        val result = VoskResultParser.segment("""{"text":"добрый день","result":[{"word":"добрый","start":0.12,"end":0.49},{"word":"день","start":0.5,"end":0.91}]}""")!!
        assertEquals(120L,result.startMs)
        assertEquals(910L,result.endMs)
        assertEquals("добрый день",result.text)
        assertNull(result.speaker)
    }
    @Test fun silenceAndInvalidTimes() {
        assertNull(VoskResultParser.segment("""{"text":""}"""))
        assertThrows(Exception::class.java) { VoskResultParser.segment("""{"text":"слово"}""") }
        assertThrows(Exception::class.java) { VoskResultParser.segment("""{"text":"слово","result":[{"start":3,"end":2}]}""") }
    }

    private val raw = """{"text":"да  нет да","result":[
        {"word":"да","start":1.12,"end":1.3,"conf":0.7},
        {"word":"нет","start":1.4,"end":1.79,"conf":0.6999},
        {"word":"да","start":1.81,"end":2.0}]}"""

    @Test fun repeatedWordsAndUnevenSpacesUseExactSourceOffsets() {
        val result = VoskResultParser.parse(raw)!!
        assertEquals(listOf("да", "нет", "да"), result.words.map { result.segment.text.substring(it.from, it.until) })
        assertEquals(listOf(0,4,8), result.words.map { it.from })
        assertEquals(listOf(1120L,1400L,1810L), result.words.map { it.startMs })
        assertEquals(listOf(700,699,null), result.words.map { it.score })
        assertEquals(listOf(false,true,false), result.words.map { it.needsReview })
    }

    @Test fun labelMismatchMissingWordsAndOverlapsPreserveTheUtteranceWithoutAnnotations() {
        val expected = VoskResultParser.segment(raw)
        for (invalid in listOf(raw.replace("да  нет", "да не"), raw.replace("\"word\":\"нет\",", ""),
            raw.replace("1.4,", "1.25,"), raw.replace("1.79,", "1.4,"))) {
            val parsed = VoskResultParser.parse(invalid)!!
            assertEquals(expected!!.startMs, parsed.segment.startMs)
            assertEquals(expected.endMs, parsed.segment.endMs)
            assertTrue(parsed.words.isEmpty())
        }
        assertTrue(VoskResultParser.parse(raw, remaining = 2)!!.words.isEmpty())
    }

    @Test fun unreliableScoreIsNeverMarkedAsAnError() {
        for (bad in listOf("-1", "1.2", "null", "{}", "\"0.2\"")) {
            val word = VoskResultParser.parse(raw.replace("0.6999", bad))!!.words[1]
            assertNull(word.score)
            assertFalse(word.needsReview)
            assertEquals(1400L, word.startMs)
        }
    }
}
