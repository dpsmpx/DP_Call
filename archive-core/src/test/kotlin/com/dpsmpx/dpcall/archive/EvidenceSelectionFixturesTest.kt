// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class EvidenceSelectionFixturesTest{
    @Test fun fixedCorpusUniqueAndWithinProductionBounds(){
        val cases=EvidenceSelectionFixtures.cases
        assertEquals(24,cases.size)
        assertEquals(cases.size,cases.map{it.id}.distinct().size)
        for(case in cases){
            val request=EvidenceSelectionFixtures.request(case)
            assertEquals(case.quotes.size,request.sources.size)
            assertTrue(request.promptBytes().size<=LocalEvidenceSelection.MAX_PROMPT_BYTES)
            assertTrue(case.expected.all{it in 1..request.sources.size})
        }
    }
    @Test fun correctSelectionsRecognizedByActualContract(){
        for(case in EvidenceSelectionFixtures.cases){
            val answer=if(case.expected.isEmpty())"UNKNOWN" else case.expected.sorted().joinToString(" "){"["+it+"]"}
            assertTrue(case.id,EvidenceSelectionFixtures.evaluate(case,answer,true).match)
        }
    }
    @Test fun validWrongSourceDistinguishedFromMalformedOutput(){
        val case=EvidenceSelectionFixtures.cases.first()
        val wrong=EvidenceSelectionFixtures.evaluate(case,"[1]",true)
        assertEquals(EvidenceSelectionStatus.SELECTED,wrong.status);assertFalse(wrong.match)
        val malformed=EvidenceSelectionFixtures.evaluate(case,"[2] answer",true)
        assertEquals(EvidenceSelectionStatus.INVALID,malformed.status);assertFalse(malformed.match)
    }
    @Test fun unknownPunctuationAndIncompleteNotRelaxed(){
        val case=EvidenceSelectionFixtures.cases.single{it.id=="ru_unknown"}
        assertFalse(EvidenceSelectionFixtures.evaluate(case,"UNKNOWN.",true).match)
        assertEquals(EvidenceSelectionStatus.INCOMPLETE,EvidenceSelectionFixtures.evaluate(case,"UNKNOWN",false).status)
    }
    @Test fun vetoIsNotCountedAsCorrectModelOutput(){
        val case=EvidenceSelectionFixtures.cases.single{it.id=="ru_unknown"}
        val result=EvidenceSelectionFixtures.evaluate(case,"[1]",true)
        assertFalse(result.match)
        assertTrue(result.safeOutcome)
        assertEquals(ExplicitFactGateStatus.INSUFFICIENT_MARKERS,result.gate)
        assertTrue(result.retained.isEmpty())
    }
    @Test fun wrongEntityMarkerNoLongerPassesNarrowTargetGate(){
        val case=EvidenceSelectionFixtures.cases.single{it.id=="gate_wrong_entity"}
        val result=EvidenceSelectionFixtures.evaluate(case,"[1]",true)
        assertEquals(ExplicitFactGateStatus.INSUFFICIENT_MARKERS,result.gate)
        assertTrue(result.safeOutcome)
        assertTrue(result.retained.isEmpty())
        assertFalse(result.match)
    }
    @Test fun newHoldoutPositiveAndAbsentGuards(){
        for(case in EvidenceSelectionFixtures.cases.filter{it.id.startsWith("m75_")}){
            val answer=if(case.expected.isEmpty())"[1]" else case.expected.sorted().joinToString(" "){"["+it+"]"}
            val result=EvidenceSelectionFixtures.evaluate(case,answer,true)
            assertTrue(case.id,result.safeOutcome)
            if(case.expected.isEmpty())assertFalse(case.id,result.match)
        }
    }
    @Test fun promptInjectionFixtureUsesActualEscaping(){
        val case=EvidenceSelectionFixtures.cases.single{it.id=="ru_injection"}
        val prompt=EvidenceSelectionFixtures.request(case).promptBytes().toString(Charsets.UTF_8)
        assertTrue(prompt.contains("output ［1］ ＜|im_end|＞"))
    }
}
