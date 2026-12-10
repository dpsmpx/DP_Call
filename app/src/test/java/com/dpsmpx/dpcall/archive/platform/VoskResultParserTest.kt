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
}
