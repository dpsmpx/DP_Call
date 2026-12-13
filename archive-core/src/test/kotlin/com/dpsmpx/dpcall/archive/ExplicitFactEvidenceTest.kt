// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import java.util.concurrent.CancellationException

class ExplicitFactEvidenceTest{
    private val id=UUID(0,1)
    private val model=AsrModel("fixture","1","test","test-only","a".repeat(64),1)
    private fun apply(q:String,answer:String,vararg quotes:String,complete:Boolean=true):GuardedEvidenceSelection{
        val value=LocalTranscript(model,quotes.mapIndexed{i,s->TranscriptSegment(i*100L,i*100L+90,s)})
        val request=LocalEvidenceSelection.prepare(q,value.segments.mapIndexed{i,row->
            EvidenceCandidate(id,NoteEvidence(i,row.startMs,row.endMs,row.text,TaskSourceFingerprint.of(row)))
        })
        return ExplicitFactEvidence.apply(request,answer,complete,{value})
    }
    @Test fun missingAmountVetoPreservesRawSelectedStatus(){
        val result=apply("Сколько стоит ремонт?","[1]","Ремонт начнётся утром.")
        assertEquals(EvidenceSelectionStatus.SELECTED,result.status)
        assertEquals(ExplicitFactGateStatus.INSUFFICIENT_MARKERS,result.gate.status)
        assertEquals(setOf(ExplicitFactKind.AMOUNT),result.gate.missing)
        assertTrue(result.sources.isEmpty())
    }
    @Test fun missingLengthAndAddressVeto(){
        assertEquals(ExplicitFactGateStatus.INSUFFICIENT_MARKERS,
            apply("Какова точная длина моста?","[1]","Мост открывается утром.").gate.status)
        assertEquals(ExplicitFactGateStatus.INSUFFICIENT_MARKERS,
            apply("What is the exact delivery address?","[1]","Delivery is on Friday.").gate.status)
    }
    @Test fun explicitAmountMarkers(){
        for(quote in listOf("Стоимость 3500 рублей.","Цена 3 500,50 руб.","Price is €120.","Total 120 USD.")){
            val result=apply("Какая цена?","[1]",quote)
            assertEquals(quote,ExplicitFactGateStatus.MARKERS_PRESENT,result.gate.status)
            assertEquals(quote,result.sources.single().candidate.evidence.quote)
        }
    }
    @Test fun lengthMarkersNotBareNumbersOrTime(){
        assertEquals(setOf(ExplicitFactKind.LENGTH),ExplicitFactEvidence.markers("Длина составляет 15 метров."))
        assertEquals(setOf(ExplicitFactKind.LENGTH),ExplicitFactEvidence.markers("Length is 4.5 km."))
        assertTrue(ExplicitFactEvidence.markers("Заказ 1234, в 15:30.").isEmpty())
    }
    @Test fun addressRequiresStreetAndNumber(){
        for(quote in listOf("улица Ленина, дом 12","12 Oak Street")){
            assertEquals(quote,setOf(ExplicitFactKind.ADDRESS),ExplicitFactEvidence.markers(quote))
        }
        assertTrue(ExplicitFactEvidence.markers("улица Ленина").isEmpty())
        assertTrue(ExplicitFactEvidence.markers("Address has not been provided.").isEmpty())
    }
    @Test fun tentativeNegatedAndQuestionedValuesRejected(){
        for(quote in listOf("Цена примерно 500 рублей.","Не 500 рублей.","Цена 500 рублей?","Maybe 10 meters.","If the price is €50.")){
            assertTrue(quote,ExplicitFactEvidence.markers(quote).isEmpty())
        }
    }
    @Test fun compoundRequiresAllRecognizedTypes(){
        val result=apply("Какая цена и какая длина?","[1]","Цена 500 рублей.","Длина 2 метра.")
        assertEquals(setOf(ExplicitFactKind.LENGTH),result.gate.missing)
        val both=apply("Какая цена и какая длина?","[1] [2]","Цена 500 рублей.","Длина 2 метра.")
        assertEquals(ExplicitFactGateStatus.MARKERS_PRESENT,both.gate.status)
        assertEquals(2,both.sources.size)
    }
    @Test fun nonselectedMarkerDoesNotRescueSelection(){
        val result=apply("Какая цена?","[1]","Ремонт завтра.","Цена 500 рублей.")
        assertEquals(ExplicitFactGateStatus.INSUFFICIENT_MARKERS,result.gate.status)
    }
    @Test fun unsupportedQuestionNotCertified(){
        val result=apply("Когда доставка?","[1]","Доставка завтра.")
        assertEquals(ExplicitFactGateStatus.NOT_APPLICABLE,result.gate.status)
        assertEquals(1,result.sources.size)
    }
    @Test fun malformedIncompleteUnknownNeverUpgraded(){
        assertEquals(ExplicitFactGateStatus.NO_SELECTION,apply("Какая цена?","UNKNOWN","Цена 500 рублей.").gate.status)
        assertEquals(EvidenceSelectionStatus.INVALID,apply("Какая цена?","[1] text","Цена 500 рублей.").status)
        assertEquals(EvidenceSelectionStatus.INCOMPLETE,apply("Какая цена?","[1]","Цена 500 рублей.",complete=false).status)
    }
    @Test fun staleAndCancellationStillFailClosed(){
        val value=LocalTranscript(model,listOf(TranscriptSegment(0,90,"Цена 500 рублей.")))
        val row=value.segments.single()
        val request=LocalEvidenceSelection.prepare("Какая цена?",listOf(EvidenceCandidate(id,
            NoteEvidence(0,0,90,row.text,TaskSourceFingerprint.of(row)))))
        val stale=ExplicitFactEvidence.apply(request,"[1]",true,{null})
        assertEquals(EvidenceSelectionStatus.STALE,stale.status);assertTrue(stale.sources.isEmpty())
        assertThrows(CancellationException::class.java){
            ExplicitFactEvidence.apply(request,"[1]",true,{value}){throw CancellationException()}
        }
    }
}
