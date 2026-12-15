// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException

class RecordingLabelSuggestionsTest {
    private val model=AsrModel("fixture","1","test","test-only","a".repeat(64),1)
    private fun transcript(vararg text:String)=LocalTranscript(model,text.mapIndexed{i,s->TranscriptSegment(i*100L,i*100L+90,s)})
    private fun evidence(vararg text:String)=RecordingLabelSuggestions.withEvidence(transcript(*text))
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

    @Test fun titleSourceIsExact(){
        val text=transcript("привет","Договор поставка сроки")
        val report=RecordingLabelSuggestions.withEvidence(text)!!
        val source=report.titleSource!!
        assertEquals(1,source.index)
        assertEquals(100L,source.startMs)
        assertEquals(190L,source.endMs)
        assertEquals(text.segments[1].text,source.quote)
        assertEquals(TaskSourceFingerprint.of(text.segments[1]),source.fingerprint)
    }
    @Test fun titleSourceMatchesCurrentOnly(){
        val report=evidence("Договор поставка сроки")!!
        assertTrue(QuestionEvidence.matches(transcript("Договор поставка сроки"),report.titleSource!!))
        assertFalse(QuestionEvidence.matches(transcript("Договор изменён сроки"),report.titleSource!!))
    }
    @Test fun tagSourceUsesFirstLiteralAndDistinctCount(){
        val report=evidence("Договор договор","договор","ДОГОВОР")!!
        val tag=report.tagSources.single()
        assertEquals("Договор",tag.tag)
        assertEquals(3,tag.observedSegments)
        assertEquals("Договор договор",tag.source.quote)
        assertEquals(0,tag.source.index)
        assertNull(report.titleSource)
    }
    @Test fun sharedQuoteAndMembership(){
        val report=evidence("project budget report","budget report")!!
        assertTrue(report.contains(report.titleSource!!))
        assertTrue(report.tagSources.all{report.contains(it.source)})
        assertFalse(report.contains(report.titleSource!!.copy(index=99)))
    }
    @Test fun titleOnly(){
        val report=evidence("project budget report")!!
        assertNotNull(report.titleSource)
        assertTrue(report.tagSources.isEmpty())
    }
    @Test fun tagOnly(){
        val report=evidence("project","project")!!
        assertNull(report.titleSource)
        assertEquals(listOf("project"),report.draft.tags)
    }
    @Test fun scanCoverage(){
        val report=evidence("привет","project budget report","project")!!
        assertEquals(3,report.scannedSegments)
        assertEquals(3,report.totalSegments)
        assertEquals(0,report.skippedLong)
        assertFalse(report.limited)
    }
    @Test fun longQuoteOmittedWithoutInventingSource(){
        val report=evidence("project "+"x".repeat(4097),"budget report scope","budget")!!
        assertEquals(1,report.skippedLong)
        assertEquals(2,report.scannedSegments)
        assertEquals(1,report.titleSource!!.index)
        assertEquals(listOf("budget"),report.draft.tags)
    }
    @Test fun limitIsReported(){
        val text=Array(RecordingLabelSuggestions.MAX_SEGMENTS+1){if(it==0)"project budget report" else "the"}
        val report=evidence(*text)!!
        assertTrue(report.limited)
        assertEquals(RecordingLabelSuggestions.MAX_SEGMENTS,report.scannedSegments)
        assertEquals(text.size,report.totalSegments)
    }
    @Test fun topTagTruncationIsReported(){
        val text="alpha bravo charlie delta echo foxtrot golf hotel"
        val report=evidence(text,text)!!
        assertTrue(report.limited)
        assertEquals(6,report.tagSources.size)
        assertEquals(report.draft.tags,report.tagSources.map{it.tag})
    }
    @Test fun evidenceNoCandidate(){assertNull(evidence("the","привет"))}
    @Test fun evidenceCancellation(){assertThrows(CancellationException::class.java){
        RecordingLabelSuggestions.withEvidence(transcript("project budget report")){throw CancellationException()}
    }}
}
