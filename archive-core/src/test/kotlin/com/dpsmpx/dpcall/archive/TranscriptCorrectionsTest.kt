// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import com.dpsmpx.dpcall.archive.tasks.TaskSourceFingerprint
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.spec.SecretKeySpec

class TranscriptCorrectionsTest{
    @get:Rule val folder=TemporaryFolder()
    private val model=AsrModel("fixture","1","test","test-only","a".repeat(64),1)
    private val segment=TranscriptSegment(100,300,"ошибка",SpeakerLabels.code(1))
    private val base=LocalTranscript(model,listOf(segment,TranscriptSegment(400,500,"другая реплика")))
    private fun edit(value:LocalTranscript,text:String?)=TranscriptCorrections.edit(value,0,TaskSourceFingerprint.of(value.segments[0]),text)
    private fun roundtrip(value:LocalTranscript):LocalTranscript{
        val out=ByteArrayOutputStream();TranscriptCodec.write(value,out)
        return TranscriptCodec.read(ByteArrayInputStream(out.toByteArray()))
    }
    @Test fun correctionPreservesTimesSpeakerModelAndOtherRows(){
        val edited=edit(base,"исправлено")
        assertEquals(segment.copy(text="исправлено"),edited.segments[0])
        assertEquals(base.segments[1],edited.segments[1]);assertEquals(model,edited.model)
        assertEquals(mapOf(0 to segment.text),edited.originalTexts)
    }
    @Test fun repeatedCorrectionsRetainFirstRecognition(){
        val edited=edit(edit(base,"первый вариант"),"второй вариант")
        assertEquals(segment.text,edited.originalTexts[0])
        assertEquals("второй вариант",edited.segments[0].text)
    }
    @Test fun restoreAndNoOp(){
        assertSame(base,edit(base,segment.text))
        val edited=edit(base,"исправлено")
        assertEquals(base,edit(edited,null))
        assertEquals(base,edit(edited,segment.text))
    }
    @Test fun staleFingerprintAndIndexRejected(){
        val edited=edit(base,"исправлено")
        assertThrows(IllegalArgumentException::class.java){TranscriptCorrections.edit(edited,0,TaskSourceFingerprint.of(segment),"новый")}
        assertThrows(IllegalArgumentException::class.java){TranscriptCorrections.edit(base,2,TaskSourceFingerprint.of(segment),"новый")}
    }
    @Test fun rejectsBlankOversizeAndInvalidUnicode(){
        for(text in listOf(" ","я".repeat(32769),"bad\u0000","\uD800")){
            assertThrows(IllegalArgumentException::class.java){edit(base,text)}
        }
        assertTrue(TranscriptCorrections.validText("я".repeat(32768)))
        assertTrue(TranscriptCorrections.validText("слово\n😀"))
    }
    @Test fun v1AndV2RemainReadable(){
        assertEquals(base,roundtrip(base))
        val diarized=base.copy(diarization=DiarizationRun.from("b".repeat(64),base.segments))
        assertEquals(diarized,roundtrip(diarized))
    }
    @Test fun v3RoundTripWithAndWithoutDiarization(){
        assertEquals(edit(base,"правка"),roundtrip(edit(base,"правка")))
        val diarized=base.copy(diarization=DiarizationRun.from("b".repeat(64),base.segments))
        val edited=edit(diarized,"правка")
        val relabeled=SpeakerLabels.relabel(edited,0,TaskSourceFingerprint.of(edited.segments[0]),2)
        assertEquals(edited.originalTexts,relabeled.originalTexts)
        assertEquals(relabeled,roundtrip(relabeled))
    }
    @Test fun invalidOriginalIndexAndTrailingBytesRejected(){
        assertThrows(IllegalArgumentException::class.java){base.copy(originalTexts=mapOf(3 to "old"))}
        val out=ByteArrayOutputStream();TranscriptCodec.write(edit(base,"правка"),out)
        assertThrows(Exception::class.java){TranscriptCodec.read(ByteArrayInputStream(out.toByteArray()+byteArrayOf(1)))}
    }
    @Test fun authenticatedEditUpdatesSearchAndLeavesAudioUnchanged(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val root=folder.newFolder().toPath()
        val a=AuthorizedArchive(EncryptedArchiveStore(root,key),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val record=(a.import(AudioSource("call.wav"){ByteArrayInputStream(byteArrayOf(1,2,3))}) as ImportResult.Added).recording
        a.saveTranscript(record.id,base)
        assertEquals(1,a.searchTranscripts("ошибка").size)
        val edited=a.correctTranscript(record.id,0,TaskSourceFingerprint.of(segment),"исправлено")
        assertTrue(a.searchTranscripts("ошибка").isEmpty())
        assertEquals(1,a.searchTranscripts("исправлено").size)
        val copy=ByteArrayOutputStream();a.copyVerified(record.id,copy)
        assertArrayEquals(byteArrayOf(1,2,3),copy.toByteArray())
        a.revoke()
        assertThrows(SecurityException::class.java){a.correctTranscript(record.id,0,TaskSourceFingerprint.of(edited.segments[0]),null)}
        val reopened=AuthorizedArchive(EncryptedArchiveStore(root,key),ArchiveSessionPolicy({0L}).apply{authenticated()})
        assertEquals(edited,reopened.transcript(record.id))
        assertEquals(base,reopened.correctTranscript(record.id,0,TaskSourceFingerprint.of(edited.segments[0]),null))
    }
    @Test fun portableBackupKeepsCorrectionAndOriginal(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val a=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val record=(a.import(AudioSource("call.wav"){ByteArrayInputStream(byteArrayOf(7))}) as ImportResult.Added).recording
        val edited=edit(base,"правка")
        a.saveTranscript(record.id,edited)
        val password="backup-fixture-password".toCharArray()
        val bytes=ByteArrayOutputStream().also{a.exportBackup(it,password)}.toByteArray()
        val parent=folder.newFolder().toPath()
        val staged=ArchiveBackup.stage(ByteArrayInputStream(bytes),password,parent)
        try{
            ArchiveBackup.validateStaged(staged,password)
            val raw=PasswordKeyEnvelope.unwrap(password,staged.passwordEnvelope)
            val restored=try{AuthorizedArchive(EncryptedArchiveStore(staged.directory,SecretKeySpec(raw,"AES")),ArchiveSessionPolicy({0L}).apply{authenticated()})}finally{raw.fill(0)}
            assertEquals(edited,restored.transcript(record.id))
            restored.revoke()
        }finally{ArchiveGenerationLayout.discardStaging(parent,staged.directory)}
    }
}
