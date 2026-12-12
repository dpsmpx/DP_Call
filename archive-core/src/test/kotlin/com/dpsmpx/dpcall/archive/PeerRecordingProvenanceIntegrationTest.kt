// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

class PeerRecordingProvenanceIntegrationTest{
    @get:Rule val folder=TemporaryFolder()
    private val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
    private val password="backup-fixture-password".toCharArray()
    private fun archive(root:Path,k:SecretKey=key)=AuthorizedArchive(
        EncryptedArchiveStore(root,k),ArchiveSessionPolicy({0L}).apply{authenticated()})
    private fun journal(a:AuthorizedArchive)=a.prepareRecording({true},{0L}).use{
        it.append(PcmFrame(PcmDirection.LOCAL,0,16000,1,160,320),ByteArray(320){42})
        it.append(PcmFrame(PcmDirection.REMOTE,0,16000,1,160,320),ByteArray(320){17})
        it.finish(0)
    }
    private fun event(id:UUID)=PeerHistoryEntry("CODE","Name",true,PeerHistoryOutcome.ANSWERED,100,1,listOf(id.toString()))
    private fun added(a:AuthorizedArchive,id:UUID,d:PcmDirection=PcmDirection.LOCAL)=
        (a.importPendingRecording(id,d).second as ImportResult.Added).recording
    @Test fun pendingLanesReopenAndMatchExactEvent(){
        val root=folder.newFolder().toPath();val a=archive(root);val id=journal(a)
        val local=added(a,id);val remote=added(a,id,PcmDirection.REMOTE)
        assertEquals(P2pRecordingOrigin(id,PcmDirection.LOCAL),local.p2pOrigin)
        assertEquals(P2pRecordingOrigin(id,PcmDirection.REMOTE),remote.p2pOrigin)
        a.revoke()
        val reopened=archive(root)
        assertEquals(setOf(local,remote),PeerRecordingIndex(listOf(event(id)),reopened.list()).recordings(event(id)).toSet())
    }
    @Test fun normalImportWithJournalNameRemainsV1(){
        val root=folder.newFolder().toPath();val a=archive(root);val id=journal(a)
        val fake=(a.import(AudioSource("P2P-$id-local.wav"){ByteArrayInputStream(byteArrayOf(1,2,3))}) as ImportResult.Added).recording
        assertNull(archive(root).list().single().p2pOrigin)
        assertTrue(PeerRecordingIndex(listOf(event(id)),listOf(fake)).recordings(event(id)).isEmpty())
    }
    @Test fun duplicatePreservesOriginalProvenance(){
        val a=archive(folder.newFolder().toPath());val first=journal(a);val second=journal(a)
        val original=added(a,first)
        val duplicate=a.importPendingRecording(second,PcmDirection.LOCAL).second as ImportResult.Duplicate
        assertEquals(original,duplicate.existing)
        assertTrue(PeerRecordingIndex(listOf(event(second)),a.list()).recordings(event(second)).isEmpty())
    }
    @Test fun duplicateUntrustedWavDoesNotAcquireOrigin(){
        val root=folder.newFolder().toPath();val a=archive(root);val id=journal(a)
        val source=EncryptedArchiveStore(root,key).pendingRecordings().source(id,PcmDirection.LOCAL){}.second
        val plain=(a.import(source) as ImportResult.Added).recording
        assertNull(plain.p2pOrigin)
        assertEquals(plain,(a.importPendingRecording(id,PcmDirection.LOCAL).second as ImportResult.Duplicate).existing)
        assertNull(a.list().single().p2pOrigin)
    }
    @Test fun protectedBackupRoundTripPreservesProvenanceAndAudio(){
        val a=archive(folder.newFolder().toPath());val id=journal(a)
        val record=added(a,id);val remote=added(a,id,PcmDirection.REMOTE)
        val original=ByteArrayOutputStream().also{a.copyVerified(record.id,it)}.toByteArray()
        val model=AsrModel("fixture","1","test","test-only","a".repeat(64),1)
        a.saveTranscript(record.id,LocalTranscript(model,listOf(TranscriptSegment(0,1,"fixture"))))
        val bytes=ByteArrayOutputStream().also{a.exportBackup(it,password)}.toByteArray()
        val parent=folder.newFolder().toPath()
        val staged=ArchiveBackup.stage(ByteArrayInputStream(bytes),password,parent)
        try{
            ArchiveBackup.validateStaged(staged,password)
            val raw=PasswordKeyEnvelope.unwrap(password,staged.passwordEnvelope)
            val restored=try{archive(staged.directory,SecretKeySpec(raw,"AES"))}finally{raw.fill(0)}
            assertEquals(a.list(),restored.list())
            assertEquals(listOf(id),restored.pendingRecordingIds())
            assertEquals(a.transcript(record.id),restored.transcript(record.id))
            assertEquals(setOf(record,remote),PeerRecordingIndex(listOf(event(id)),restored.list()).recordings(event(id)).toSet())
            val copy=ByteArrayOutputStream();restored.copyVerified(record.id,copy)
            assertArrayEquals(original,copy.toByteArray())
            assertTrue(PeerRecordingIndex(emptyList(),restored.list()).recordings(event(id)).isEmpty())
            restored.revoke()
        }finally{ArchiveGenerationLayout.discardStaging(parent,staged.directory)}
    }
    @Test fun swappedMetadataFailsDeepRestoreValidation(){
        val root=folder.newFolder().toPath();val a=archive(root);val id=journal(a)
        val local=added(a,id);val remote=added(a,id,PcmDirection.REMOTE)
        Files.copy(root.resolve("${local.id}/meta.enc"),root.resolve("${remote.id}/meta.enc"),
            java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        assertThrows(Exception::class.java){ArchiveRestoreValidation.validate(root,key)}
    }
    @Test fun systemAssociationRejectsAuthenticatedP2pButAllowsOrdinaryAudio(){
        val a=archive(folder.newFolder().toPath());val record=added(a,journal(a))
        val ordinary=(a.import(AudioSource("other.wav"){ByteArrayInputStream(byteArrayOf(9))}) as ImportResult.Added).recording
        val call=SystemCallEntry(1,100,1,SystemCallKind.INCOMING,"9001")
        a.importSystemHistory(listOf(call))
        assertThrows(IllegalArgumentException::class.java){a.linkSystemCallRecording(SystemCallHistory.key(call),record.id)}
        assertTrue(a.systemCallLinks().isEmpty())
        assertEquals(ordinary.id,a.linkSystemCallRecording(SystemCallHistory.key(call),ordinary.id).single().recordingId)
    }
}
