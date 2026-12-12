// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveCoverageTest{
    @get:Rule val folder=TemporaryFolder()
    private val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
    private val model=AsrModel("fixture","1","test","test-only","a".repeat(64),1)
    private fun archive(root:Path)=AuthorizedArchive(EncryptedArchiveStore(root,key),ArchiveSessionPolicy({0L}).apply{authenticated()})
    private fun source(n:Int)=AudioSource("$n.mp3",1){ByteArrayInputStream(byteArrayOf(n.toByte()))}
    private fun add(a:AuthorizedArchive,n:Int):UUID=(a.import(source(n)) as ImportResult.Added).recording.id
    private fun text(a:AuthorizedArchive,id:UUID,value:String)=a.saveTranscript(id,LocalTranscript(model,listOf(TranscriptSegment(0,1,value))))
    private fun corrupt(root:Path,id:UUID,name:String):ByteArray{
        val p=root.resolve(id.toString()).resolve(name)
        val bytes=Files.readAllBytes(p);bytes[25]=(bytes[25].toInt() xor 1).toByte();Files.write(p,bytes)
        return bytes
    }
    @Test fun partialCatalogDoesNotPublishIncompleteDedupIndex(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val good=add(a,1);val bad=add(a,2)
        val damaged=corrupt(root,bad,"meta.enc")
        a.revoke()
        val reopened=archive(root)
        val report=reopened.inspectCatalog()
        assertEquals(1,report.metadataFailures);assertEquals(listOf(good),report.records.map{it.id})
        assertThrows(Exception::class.java){reopened.list()}
        assertThrows(Exception::class.java){reopened.import(source(3))}
        assertArrayEquals(damaged,Files.readAllBytes(root.resolve(bad.toString()).resolve("meta.enc")))
        assertEquals(1,reopened.openAudio(good).use{it.readAt(0,ByteArray(1),0,1)})
    }
    @Test fun allUnreadableFailsClosed(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val bad=add(a,1);corrupt(root,bad,"meta.enc");a.revoke()
        assertThrows(Exception::class.java){archive(root).inspectCatalog()}
    }
    @Test fun searchAvailableReportsMetadataFailures(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val good=add(a,1);val bad=add(a,2)
        text(a,good,"проверка");corrupt(root,bad,"meta.enc");a.revoke()
        val report=archive(root).searchAvailableTranscripts("проверка")
        assertEquals(1,report.metadataFailures);assertEquals(0,report.transcriptFailures)
        assertEquals(good,report.hits.single().recordingId)
    }
    @Test fun searchAvailableReportsTranscriptFailureAndDoesNotCachePartial(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val good=add(a,1);val bad=add(a,2)
        text(a,good,"проверка");text(a,bad,"проверка")
        val file=root.resolve(bad.toString()).resolve("transcript.enc")
        val original=Files.readAllBytes(file);corrupt(root,bad,"transcript.enc")
        val report=a.searchAvailableTranscripts("проверка")
        assertEquals(1,report.transcriptFailures);assertEquals(good,report.hits.single().recordingId)
        Files.write(file,original)
        val retry=a.searchAvailableTranscripts("проверка")
        assertEquals(0,retry.transcriptFailures);assertEquals(2,retry.hits.size)
    }
    @Test fun strictSearchRemainsStrict(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val bad=add(a,1);text(a,bad,"проверка");corrupt(root,bad,"transcript.enc")
        assertThrows(Exception::class.java){a.searchTranscripts("проверка")}
        assertEquals(1,a.searchAvailableTranscripts("проверка").transcriptFailures)
    }
    @Test fun diagnosticReportsPartialCatalog(){
        val root=folder.newFolder().toPath();val a=archive(root)
        add(a,1);val bad=add(a,2);corrupt(root,bad,"meta.enc");a.revoke()
        val report=archive(root).diagnoseAsr(true)
        assertEquals(1,report.metadataFailures);assertEquals(1,report.records);assertEquals(1,report.audioVerified)
    }
    @Test fun partialReadStillRequiresAuthorizationAndCancellation(){
        val a=archive(folder.newFolder().toPath());add(a,1)
        assertThrows(CancellationException::class.java){a.searchAvailableTranscripts("a",cancelled={true})}
        a.revoke()
        assertThrows(SecurityException::class.java){a.inspectCatalog()}
        assertThrows(SecurityException::class.java){a.searchAvailableTranscripts("a")}
    }
}
