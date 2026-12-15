// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import java.util.UUID
import java.util.concurrent.CancellationException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class DetailedConversationOutlineTest {
    private val id=UUID.randomUUID()
    private val model=AsrModel("fixture","1","test","test-only","a".repeat(64),1)
    private fun transcript(vararg rows:String)=LocalTranscript(model,rows.mapIndexed{i,s->
        TranscriptSegment(i*100L,i*100L+90,s)
    })
    private fun full(input:LocalTranscript)=RussianConversationNotes.analyze(id,input)
    private fun outline(input:LocalTranscript)=ConversationAnalysisTemplate.OUTLINE.select(full(input),input)
    private fun timeline(size:Int)=transcript(*Array(size){"Обсуждение поставки номер "+it})

    @Test fun moreDetailedThanCompactSummary(){
        val result=full(timeline(96))
        assertEquals(6,result.notes.count{it.kind==NoteKind.SUMMARY})
        assertEquals(24,result.notes.count{it.kind==NoteKind.DETAIL})
    }
    @Test fun chronologicalAcrossWholeTranscript(){
        val notes=outline(timeline(96)).notes
        assertEquals((0 until 96 step 4).toList(),notes.map{it.evidence.index})
    }
    @Test fun allShortDistinctSubstantiveRows(){
        val notes=outline(timeline(5)).notes
        assertEquals((0..4).toList(),notes.map{it.evidence.index})
    }
    @Test fun exactQuoteAndFingerprint(){
        val input=transcript("Договор поставки","Возможно, перенесём встречу?")
        val notes=outline(input).notes
        assertEquals(2,notes.size)
        notes.forEach{
            val row=input.segments[it.evidence.index]
            assertEquals(row.text,it.evidence.quote)
            assertEquals(row.startMs,it.evidence.startMs)
            assertEquals(row.endMs,it.evidence.endMs)
            assertEquals(TaskSourceFingerprint.of(row),it.evidence.fingerprint)
            assertTrue(QuestionEvidence.matches(input,it.evidence))
        }
    }
    @Test fun singleSubstantiveWord(){
        val result=outline(transcript("Договор"))
        assertEquals("Договор",result.notes.single().evidence.quote)
    }
    @Test fun exactRepetitionsOmitted(){
        assertEquals(1,outline(transcript("Договор поставки","ДОГОВОР ПОСТАВКИ")).notes.size)
    }
    @Test fun fillerAndEmpty(){
        assertTrue(outline(transcript("привет","спасибо","ладно")).notes.isEmpty())
        assertTrue(outline(transcript()).notes.isEmpty())
    }
    @Test fun longRowsExcluded(){
        val result=outline(transcript("договор".repeat(700),"Договор поставки"))
        assertEquals(1,result.skippedLong)
        assertEquals(1,result.notes.single().evidence.index)
    }
    @Test fun commitmentsPreferredWithinBucket(){
        val rows=Array(48){"Обсуждение поставки номер "+it}
        rows[1]="Я обещаю проверить договор"
        assertEquals(1,outline(transcript(*rows)).notes.first().evidence.index)
    }
    @Test fun selectionDoesNotExpandExistingTemplates(){
        val input=transcript("Я обещаю проверить договор")
        val result=ConversationAnalysisTemplate.COMMITMENTS.select(full(input),input)
        assertFalse(result.notes.any{it.kind==NoteKind.DETAIL})
        assertEquals(setOf(NoteKind.DETAIL),ConversationAnalysisTemplate.OUTLINE.kinds)
    }
    @Test fun staleQuoteRejected(){
        val input=transcript("Договор поставки")
        assertThrows(IllegalArgumentException::class.java){
            ConversationAnalysisTemplate.OUTLINE.select(full(input),transcript("Договор расторгнут"))
        }
    }
    @Test fun existingExportFormatsRetainEvidence(){
        val result=outline(timeline(30))
        for(format in TranscriptExportFormat.analysisFormats){
            val bytes=AnalysisExport.encode(result,ConversationAnalysisTemplate.OUTLINE,format)
            val output=String(bytes,Charsets.UTF_8)
            assertTrue(output.contains("DETAIL"))
            assertTrue(output.contains(result.notes.first().evidence.fingerprint))
            assertTrue(output.contains(result.notes.last().evidence.quote))
            val plan=AnalysisExport.prepare(result,ConversationAnalysisTemplate.OUTLINE,format)
            assertArrayEquals(bytes,AnalysisExport.resolve(plan,result))
        }
    }
    @Test fun namedTemplateRoundTrip(){
        val rows=SavedAnalysisTemplates.update(emptyList(),null,
            AnalysisTemplateDraft("Конспект",ConversationAnalysisTemplate.OUTLINE.kinds))
        val out=ByteArrayOutputStream()
        SavedAnalysisTemplatesCodec.write(rows,out){}
        assertEquals(rows,SavedAnalysisTemplatesCodec.read(ByteArrayInputStream(out.toByteArray())){})
    }
    @Test fun cancellation(){
        var checks=0
        assertThrows(CancellationException::class.java){
            RussianConversationNotes.analyze(id,timeline(96)){if(++checks==20)throw CancellationException()}
        }
    }
}
