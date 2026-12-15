// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException

class RecordingLabelSuggestionsTest {
    private fun suggest(vararg text:String)=RecordingLabelSuggestions.suggest(text.asSequence())
    @Test fun noText(){assertNull(suggest())}
    @Test fun stopWords(){assertNull(suggest("hello and the","привет это что"))}
    @Test fun firstExtractiveTitle(){assertEquals("Договор поставка сроки",suggest("Договор поставка сроки")?.title)}
    @Test fun repeatedAcrossSegments(){assertEquals(listOf("Договор"),suggest("Договор","договор")?.tags)}
    @Test fun repeatedInsideOneSegmentNotTag(){assertNull(suggest("договор договор"))}
    @Test fun stableFrequencyOrder(){assertEquals(listOf("project","budget"),suggest("budget project","project","budget project")?.tags)}
    @Test fun tieOrder(){assertEquals(listOf("budget","project"),suggest("budget project","project budget")?.tags)}
    @Test fun normalizedDuplicates(){assertEquals(listOf("ＡＢＣ"),suggest("ＡＢＣ","ABC")?.tags)}
    @Test fun noLongTokenSplitting(){assertNull(suggest("a".repeat(33),"a".repeat(33)))}
    @Test fun noNumericTags(){assertNull(suggest("12345","12345"))}
    @Test fun maxTags(){
        val text="alpha bravo charlie delta echo foxtrot golf hotel"
        assertEquals(6,suggest(text,text)?.tags?.size)
    }
    @Test fun segmentLimit(){
        assertNull(RecordingLabelSuggestions.suggest(sequence{repeat(RecordingLabelSuggestions.MAX_SEGMENTS){yield("the")};yield("project budget report")}))
    }
    @Test fun charLimit(){assertNull(suggest("x".repeat(RecordingLabelSuggestions.MAX_CHARS+1),"project budget report"))}
    @Test fun cancellation(){assertThrows(CancellationException::class.java){
        RecordingLabelSuggestions.suggest(sequenceOf("project budget report")){throw CancellationException()}
    }}
}
