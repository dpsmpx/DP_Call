// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint

class AnalysisExportTest{
    @get:Rule val folder=TemporaryFolder()
    private val id=UUID.randomUUID()
    private val model=AsrModel("test","1","test","test","a".repeat(64),1)
    private val template=ConversationAnalysisTemplate(setOf(NoteKind.PROMISE))
    private fun text(vararg rows:String)=LocalTranscript(model,rows.mapIndexed{i,s->TranscriptSegment(i*100L,i*100L+90,s)})
    private val input=text("Я обещаю проверить договор.","Приватный фрагмент.")
    private val report=template.select(RussianConversationNotes.analyze(id,input),input)
    private fun encode(format:TranscriptExportFormat=TranscriptExportFormat.JSON,r:ConversationNotes=report)=
        String(AnalysisExport.encode(r,template,format),Charsets.UTF_8)
    @Test fun jsonContainsSource(){
        val output=encode();assertTrue(output.contains(id.toString()));assertTrue(output.contains("\"segmentIndex\":0"))
        assertTrue(output.contains(report.notes.single().evidence.fingerprint))
        assertTrue(output.contains("\"startMs\":0"));assertTrue(output.contains("\"endMs\":90"))
    }
    @Test fun excludedTextNotExported(){assertFalse(encode().contains("Приватный фрагмент"))}
    @Test fun jsonEscaping(){
        val source=text("Я обещаю проверить \"договор\".")
        val result=template.select(RussianConversationNotes.analyze(id,source),source)
        assertTrue(encode(r=result).contains("\\\"договор\\\""))
    }
    @Test fun markdownEscaping(){
        val source=text("Я обещаю проверить [договор].")
        val result=template.select(RussianConversationNotes.analyze(id,source),source)
        assertTrue(encode(TranscriptExportFormat.MARKDOWN,result).contains("\\[договор\\]"))
    }
    @Test fun plainTextContainsCategory(){assertTrue(encode(TranscriptExportFormat.TXT).contains("PROMISE"))}
    @Test fun coverageAndCandidateLabel(){
        assertTrue(encode().contains("analysis_candidates"));assertTrue(encode().contains("\"totalSegments\":2"))
    }
    @Test fun deterministicForAllFormats(){
        for(format in TranscriptExportFormat.analysisFormats){
            val plan=AnalysisExport.prepare(report,template,format)
            assertArrayEquals(AnalysisExport.encode(report,template,format),AnalysisExport.resolve(plan,report))
        }
    }
    @Test fun subtitleNotAnAnalysisFormat(){
        for(format in listOf(TranscriptExportFormat.SRT,TranscriptExportFormat.VTT))
            assertThrows(IllegalArgumentException::class.java){AnalysisExport.prepare(report,template,format)}
    }
    @Test fun changedReportRejected(){
        val plan=AnalysisExport.prepare(report,template,TranscriptExportFormat.JSON)
        assertThrows(IllegalArgumentException::class.java){AnalysisExport.resolve(plan,report.copy(notes=emptyList()))}
    }
    @Test fun changedCoverageRejected(){
        val plan=AnalysisExport.prepare(report,template,TranscriptExportFormat.JSON)
        assertThrows(IllegalArgumentException::class.java){AnalysisExport.resolve(plan,report.copy(limited=!report.limited))}
    }
    @Test fun wrongRecordingRejected(){
        val plan=AnalysisExport.prepare(report,template,TranscriptExportFormat.JSON)
        assertThrows(IllegalArgumentException::class.java){AnalysisExport.resolve(plan,report.copy(recordingId=UUID.randomUUID()))}
    }
    @Test fun wrongCategoryRejected(){
        val changed=report.copy(notes=listOf(report.notes.single().copy(kind=NoteKind.DATE)))
        assertThrows(IllegalArgumentException::class.java){encode(r=changed)}
    }
    @Test fun oversizedReportRejected(){
        assertThrows(IllegalArgumentException::class.java){encode(r=report.copy(notes=List(161){report.notes.single()}))}
    }
    @Test fun cancellationPropagates(){
        assertThrows(CancellationException::class.java){AnalysisExport.prepare(report,template,TranscriptExportFormat.JSON){throw CancellationException()}}
    }
    @Test fun authenticatedCurrentEvidenceAndReauth(){
        val secret=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val root=folder.newFolder().toPath()
        fun archive()=AuthorizedArchive(EncryptedArchiveStore(root,secret),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val a=archive()
        val record=(a.import(AudioSource("call.wav"){ByteArrayInputStream(byteArrayOf(1,2,3))}) as ImportResult.Added).recording
        a.saveTranscript(record.id,input)
        val current=a.analyzeTemplate(record.id,template)
        val plan=a.prepareAnalysisExport(record,template,current,TranscriptExportFormat.JSON)
        a.revoke()
        assertThrows(SecurityException::class.java){a.resolveAnalysisExport(plan)}
        val next=archive()
        assertTrue(String(next.resolveAnalysisExport(plan),Charsets.UTF_8).contains("договор"))
        next.correctTranscript(record.id,0,TaskSourceFingerprint.of(input.segments[0]),"Обсудили договор")
        assertThrows(IllegalArgumentException::class.java){next.resolveAnalysisExport(plan)}
        assertThrows(IllegalArgumentException::class.java){next.prepareAnalysisExport(record,template,current,TranscriptExportFormat.JSON)}
    }
}
