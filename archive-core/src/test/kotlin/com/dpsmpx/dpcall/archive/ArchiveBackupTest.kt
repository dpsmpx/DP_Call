// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveBackupTest{
    @get:Rule val folder=TemporaryFolder()
    private val password="backup-fixture-password".toCharArray()
    private val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
    private fun archive(root:Path)=AuthorizedArchive(EncryptedArchiveStore(root,key),ArchiveSessionPolicy({0L}).apply{authenticated()})
    private fun export(a:AuthorizedArchive)=ByteArrayOutputStream().also{a.exportBackup(it,password)}.toByteArray()
    private fun fixture(root:Path):Pair<AuthorizedArchive,UUID>{
        val a=archive(root)
        val id=(a.import(AudioSource("private-call.mp3"){ByteArrayInputStream(byteArrayOf(1,2,3))}) as ImportResult.Added).recording.id
        val model=AsrModel("fixture","1","test","test-only","a".repeat(64),1)
        a.saveTranscript(id,LocalTranscript(model,listOf(TranscriptSegment(0,1,"private text"))))
        a.saveAsrQueue(PendingAsrQueue(model.sha256,listOf(id)))
        return a to id
    }
    @Test fun portableRoundTripPreservesRecordTranscriptAndQueue(){
        val (a,id)=fixture(folder.newFolder().toPath())
        val bytes=export(a)
        val report=ArchiveBackup.verify(ByteArrayInputStream(bytes),password)
        assertEquals(4,report.files)
        val restored=ArchiveBackup.stage(ByteArrayInputStream(bytes),password,folder.newFolder().toPath())
        assertEquals(report,restored.report)
        val raw=PasswordKeyEnvelope.unwrap(password,restored.passwordEnvelope)
        val store=try{EncryptedArchiveStore(restored.directory,SecretKeySpec(raw,"AES"))}finally{raw.fill(0)}
        val opened=AuthorizedArchive(store,ArchiveSessionPolicy({0L}).apply{authenticated()})
        assertEquals(a.list(),opened.list())
        assertEquals(a.transcript(id),opened.transcript(id))
        assertEquals(a.pendingAsrQueue(),opened.pendingAsrQueue())
        val out=ByteArrayOutputStream();opened.copyVerified(id,out);assertArrayEquals(byteArrayOf(1,2,3),out.toByteArray())
    }
    @Test fun wrongPasswordRejected(){
        val (a,_)=fixture(folder.newFolder().toPath())
        assertThrows(Exception::class.java){ArchiveBackup.verify(ByteArrayInputStream(export(a)),"wrong-password".toCharArray())}
    }
    @Test fun tamperingAndTrailingDataRejected(){
        val (a,_)=fixture(folder.newFolder().toPath());val bytes=export(a)
        val corrupt=bytes.copyOf();corrupt[corrupt.size-40]=(corrupt[corrupt.size-40].toInt() xor 1).toByte()
        assertThrows(Exception::class.java){ArchiveBackup.verify(ByteArrayInputStream(corrupt),password)}
        assertThrows(Exception::class.java){ArchiveBackup.verify(ByteArrayInputStream(bytes+byteArrayOf(1)),password)}
    }
    @Test fun truncatedRestoreLeavesNoStagingFiles(){
        val (a,_)=fixture(folder.newFolder().toPath());val bytes=export(a)
        val parent=folder.newFolder().toPath()
        assertThrows(Exception::class.java){ArchiveBackup.stage(ByteArrayInputStream(bytes.copyOf(bytes.size-1)),password,parent)}
        assertEquals(0,parent.toFile().listFiles()!!.size)
    }
    @Test fun allowlistRejectsTraversalAndUnrecognizedPaths(){
        assertFalse(ArchiveBackup.allowed("../asr-queue.enc"))
        assertFalse(ArchiveBackup.allowed("/asr-queue.enc"))
        assertFalse(ArchiveBackup.allowed("key-envelope"))
        assertFalse(ArchiveBackup.allowed(".p2p-recordings/.recording-test/key.enc"))
        assertTrue(ArchiveBackup.allowed("tasks.enc"))
        assertTrue(ArchiveBackup.allowed("${UUID.randomUUID()}/audio.enc"))
    }
    @Test fun excludesTemporaryAndUnrelatedFiles(){
        val root=folder.newFolder().toPath();val (a,_)=fixture(root)
        Files.write(root.resolve(".queue-test.part"),byteArrayOf(9))
        Files.write(root.resolve("unrelated"),byteArrayOf(9))
        assertEquals(4,ArchiveBackup.verify(ByteArrayInputStream(export(a)),password).files)
    }
    @Test fun cancellationAndRevocationFailClosed(){
        val (a,_)=fixture(folder.newFolder().toPath())
        assertThrows(java.util.concurrent.CancellationException::class.java){a.exportBackup(ByteArrayOutputStream(),password,{true})}
        a.revoke()
        assertThrows(SecurityException::class.java){a.exportBackup(ByteArrayOutputStream(),password)}
    }
    @Test fun progressWithinLargeFileIsMonotonicAndMatchesReport(){
        val a=archive(folder.newFolder().toPath())
        a.import(AudioSource("large.mp3"){ByteArrayInputStream(ByteArray(300_000){7})})
        val out=ByteArrayOutputStream()
        val written=ArrayList<Long>()
        val report=a.exportBackup(out,password,progress={written.add(it)})
        assertTrue(written.size>4)
        assertEquals(written.sorted(),written)
        assertEquals(report.ciphertextBytes,written.last())
        val verified=ArrayList<Long>()
        assertEquals(report,ArchiveBackup.verify(ByteArrayInputStream(out.toByteArray()),password,progress={verified.add(it)}))
        assertEquals(written,verified)
    }
    @Test fun cancellationDuringVerificationStopsBeforeAuthentication(){
        val a=archive(folder.newFolder().toPath())
        a.import(AudioSource("large.mp3"){ByteArrayInputStream(ByteArray(300_000){7})})
        val bytes=export(a)
        var cancelled=false
        assertThrows(java.util.concurrent.CancellationException::class.java){
            ArchiveBackup.verify(ByteArrayInputStream(bytes),password,{cancelled}){cancelled=true}
        }
    }
    @Test fun cancellationDuringExportDoesNotProduceVerifiedContainer(){
        val a=archive(folder.newFolder().toPath())
        a.import(AudioSource("large.mp3"){ByteArrayInputStream(ByteArray(300_000){7})})
        val out=ByteArrayOutputStream()
        var cancelled=false
        assertThrows(java.util.concurrent.CancellationException::class.java){
            a.exportBackup(out,password,{cancelled}){cancelled=true}
        }
        assertThrows(Exception::class.java){ArchiveBackup.verify(ByteArrayInputStream(out.toByteArray()),password)}
    }
    @Test fun emptyArchiveRoundTrip(){
        val a=archive(folder.newFolder().toPath())
        assertEquals(ArchiveBackupReport(0,0),ArchiveBackup.verify(ByteArrayInputStream(export(a)),password))
    }
}
