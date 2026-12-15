// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator

class TranscriptExportEvidenceTest{
    @get:Rule val folder=TemporaryFolder()
    private val id=UUID.randomUUID()
    private val model=AsrModel("fixture","1","test","test-only","a".repeat(64),1)
    private val row=TranscriptSegment(100,300,"слово \"цитата\"\n😀",SpeakerLabels.code(1))
    private val base=LocalTranscript(model,listOf(row))
    private val taskId=UUID.randomUUID()
    private val proposal=TaskProposal(taskId,CallTaskKind.TASK,"Проверить",evidence=TaskEvidence(id,100,300),sourceFingerprint=TaskSourceFingerprint.of(row))
    private val task=CallTaskRules.confirm(proposal,Task(taskId.toString(),"Проверить"),1)
    private fun export(format:TranscriptExportFormat,value:LocalTranscript=base):String{
        val out=ByteArrayOutputStream();TranscriptExport.write(id,value,format,out);return out.toString("UTF-8")
    }
    @Test fun textIncludesTimeAndUnicode(){
        val text=export(TranscriptExportFormat.TXT)
        assertTrue(text.contains("00:00:00.100"));assertTrue(text.contains(row.text))
    }
    @Test fun markdownTreatsContentAsLiteral(){
        val value=base.copy(segments=listOf(row.copy(text="[link](https://example.com)\n<script>")))
        val text=export(TranscriptExportFormat.MARKDOWN,value)
        assertTrue(text.contains("\\[link\\]\\("));assertTrue(text.contains("> \\<script\\>"))
    }
    @Test fun jsonEscapesQuotesNewlinesAndUnicode(){
        val text=export(TranscriptExportFormat.JSON)
        assertTrue(text.contains("\"startMs\":100"))
        assertTrue(text.contains("\\\"цитата\\\"\\n\\ud83d\\ude00"))
        assertTrue(text.contains("\"corrected\":false"))
    }
    @Test fun originalRecognitionNotExported(){
        val edited=TranscriptCorrections.edit(base,0,TaskSourceFingerprint.of(row),"исправлено")
        for(format in TranscriptExportFormat.transcriptFormats){
            val text=export(format,edited)
            assertTrue(text.contains("исправлено"));assertFalse(text.contains("цитата"))
        }
        assertTrue(export(TranscriptExportFormat.JSON,edited).contains("\"corrected\":true"))
    }
    @Test fun cancellationInterruptsExport(){
        var checks=0
        assertThrows(CancellationException::class.java){
            TranscriptExport.write(id,base,TranscriptExportFormat.JSON,ByteArrayOutputStream()){
                if(++checks==4)throw CancellationException()
            }
        }
    }
    @Test fun taskFingerprintPersistsAndLegacyIsUnknown(){
        fun roundtrip(value:CallTask):CallTask{
            val out=ByteArrayOutputStream();PrivateTaskCodec.write(PrivateTaskLedger(listOf(value)),out)
            return PrivateTaskCodec.read(ByteArrayInputStream(out.toByteArray())).tasks.single()
        }
        assertEquals(task,roundtrip(task))
        val legacy=task.copy(sourceFingerprint=null)
        assertEquals(legacy,roundtrip(legacy))
        assertEquals(TaskEvidenceStatus.LEGACY,TaskEvidenceChecks.review(legacy,base).status)
    }
    @Test fun exactQuoteAndCorrectedQuote(){
        assertEquals(TaskEvidenceReview(TaskEvidenceStatus.CURRENT,row.text),TaskEvidenceChecks.review(task,base))
        val edited=TranscriptCorrections.edit(base,0,TaskSourceFingerprint.of(row),"исправлено")
        assertEquals(TaskEvidenceStatus.CHANGED,TaskEvidenceChecks.review(task,edited).status)
    }
    @Test fun speakerChangeAndMissingTimes(){
        assertEquals(TaskEvidenceStatus.CHANGED,TaskEvidenceChecks.review(task,base.copy(segments=listOf(row.copy(speaker=null)))).status)
        assertEquals(TaskEvidenceStatus.MISSING,TaskEvidenceChecks.review(task,base.copy(segments=listOf(row.copy(startMs=101)))).status)
        assertEquals(TaskEvidenceStatus.MISSING,TaskEvidenceChecks.review(task,null).status)
    }
    @Test fun identicalMultipleMatchesAreAmbiguous(){
        assertEquals(TaskEvidenceStatus.AMBIGUOUS,TaskEvidenceChecks.review(task,base.copy(segments=listOf(row,row))).status)
    }
    @Test fun authorizedExportAndReviewAfterCorrection(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val archive=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val record=(archive.import(AudioSource("call.wav"){ByteArrayInputStream(byteArrayOf(1,2,3))}) as ImportResult.Added).recording
        archive.saveTranscript(record.id,base)
        archive.confirmTask(proposal.copy(evidence=TaskEvidence(record.id,100,300)),Task(taskId.toString(),"Проверить"),1)
        assertEquals(TaskEvidenceStatus.CURRENT,archive.reviewTaskEvidence(taskId.toString()).status)
        archive.correctTranscript(record.id,0,TaskSourceFingerprint.of(row),"новый текст")
        assertEquals(TaskEvidenceStatus.CHANGED,archive.reviewTaskEvidence(taskId.toString()).status)
        val out=ByteArrayOutputStream();archive.exportTranscript(record.id,TranscriptExportFormat.TXT,out)
        assertTrue(out.toString("UTF-8").contains("новый текст"))
        archive.revoke()
        assertThrows(SecurityException::class.java){archive.exportTranscript(record.id,TranscriptExportFormat.TXT,ByteArrayOutputStream())}
        assertThrows(SecurityException::class.java){archive.reviewTaskEvidence(taskId.toString())}
    }
}
