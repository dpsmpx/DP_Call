// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator

class ArchiveAnalysisBoundaryTest{
    @get:Rule val folder=TemporaryFolder()
    private val model=AsrModel("fixture","1","test","test-only","a".repeat(64),1)
    private fun fixture():Triple<AuthorizedArchive,ArchiveRecording,EvidenceCandidate>{
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val archive=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key),
            ArchiveSessionPolicy({0L}).apply{authenticated()})
        val record=(archive.import(AudioSource("call.wav"){byteArrayOf(1,2,3).inputStream()}) as ImportResult.Added).recording
        val row=TranscriptSegment(0,100,"Ремонт стоит 500 рублей.")
        archive.saveTranscript(record.id,LocalTranscript(model,listOf(row)))
        val candidate=EvidenceCandidate(record.id,NoteEvidence(0,row.startMs,row.endMs,row.text,TaskSourceFingerprint.of(row)))
        return Triple(archive,record,candidate)
    }
    @Test fun cancellationCheckReevaluatesAndPrioritizesAuthorization(){
        var allowed=true;var cancelled=false;var reads=0
        val check=archiveCancellationCheck({if(!allowed)throw SecurityException("locked")},{reads++;cancelled},"cancelled")
        check();assertEquals(1,reads)
        cancelled=true
        assertThrows(CancellationException::class.java){check()}
        allowed=false
        assertThrows(SecurityException::class.java){check()}
        assertEquals(2,reads)
    }
    @Test fun allAnalysisEntryPointsRejectCancelled(){
        val (archive,record,source)=fixture()
        val question="Сколько стоит ремонт?"
        val request=archive.prepareEvidenceSelection(question,listOf(source))
        val stop={true}
        val operations:List<()->Any?> = listOf(
            {archive.reviewTaskEvidence("missing",stop)},
            {archive.analyzeConversation(record.id,stop)},
            {archive.questionConversation(record.id,question,stop)},
            {archive.questionArchive(question,cancelled=stop)},
            {archive.relatedConversations(record.id,cancelled=stop)},
            {archive.prepareEvidenceSelection(question,listOf(source),stop)},
            {archive.preparePrioritizedEvidenceSelection(question,listOf(source),stop)},
            {archive.resolveEvidenceSelection(request,"[1]",true,stop)},
            {archive.resolveGuardedEvidenceSelection(request,"[1]",true,stop)})
        operations.forEach{operation->assertThrows(CancellationException::class.java){operation()}}
    }
    @Test fun allAnalysisEntryPointsRejectRevokedEvenIfCancelled(){
        val (archive,record,source)=fixture()
        val question="Сколько стоит ремонт?"
        val request=archive.prepareEvidenceSelection(question,listOf(source))
        archive.revoke()
        val stop={true}
        val operations:List<()->Any?> = listOf(
            {archive.reviewTaskEvidence("missing",stop)},
            {archive.analyzeConversation(record.id,stop)},
            {archive.questionConversation(record.id,question,stop)},
            {archive.questionArchive(question,cancelled=stop)},
            {archive.relatedConversations(record.id,cancelled=stop)},
            {archive.prepareEvidenceSelection(question,listOf(source),stop)},
            {archive.preparePrioritizedEvidenceSelection(question,listOf(source),stop)},
            {archive.resolveEvidenceSelection(request,"UNKNOWN",true,stop)},
            {archive.resolveGuardedEvidenceSelection(request,"UNKNOWN",true,stop)})
        operations.forEach{operation->assertThrows(SecurityException::class.java){operation()}}
    }
    @Test fun cachedSearchInvalidatedByCorrectionAndRevocation(){
        val (archive,record,source)=fixture()
        assertEquals(record.id,archive.searchTranscripts("ремонт").single().recordingId)
        archive.correctTranscript(record.id,0,source.evidence.fingerprint,"Договор готов.")
        assertTrue(archive.searchTranscripts("ремонт").isEmpty())
        assertEquals(record.id,archive.searchAvailableTranscripts("договор").hits.single().recordingId)
        val index=archive.buildTranscriptIndex()
        archive.revoke()
        assertThrows(SecurityException::class.java){archive.searchTranscripts("договор")}
        assertThrows(SecurityException::class.java){archive.searchAvailableTranscripts("договор")}
        assertThrows(SecurityException::class.java){archive.buildTranscriptIndex()}
        assertThrows(SecurityException::class.java){index.search("договор")}
        index.close()
    }
    @Test fun cancelledIndexBuildDoesNotPoisonNextSearch(){
        val (archive,record,_)=fixture()
        assertThrows(CancellationException::class.java){archive.buildTranscriptIndex{true}}
        assertEquals(record.id,archive.searchTranscripts("ремонт").single().recordingId)
    }
}
