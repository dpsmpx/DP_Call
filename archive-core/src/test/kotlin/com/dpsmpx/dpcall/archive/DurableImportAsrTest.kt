// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.util.UUID
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DurableImportAsrTest{
    @get:Rule val folder=TemporaryFolder()
    private val hash="a".repeat(64)
    private val auto=AutoAsrPolicy(AutoAsrPolicy.Mode.AFTER_IMPORT)
    private val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
    private fun archive(root:java.nio.file.Path)=AuthorizedArchive(EncryptedArchiveStore(root,key),
        ArchiveSessionPolicy({0L}).apply{authenticated()})
    private fun source(n:Int)=AudioSource("$n.mp3",1){ByteArrayInputStream(byteArrayOf(n.toByte()))}
    private fun id(result:ImportResult)=(result as ImportResult.Added).recording.id
    @Test fun committedImportRecoversAfterReopen(){
        val root=folder.newFolder().toPath()
        val a=archive(root)
        val recorded=id(a.importWithAsrIntent(source(1),hash))
        assertNull(a.pendingAsrQueue())
        val marker=root.resolve(recorded.toString()).resolve("asr-intent.enc")
        assertFalse(String(Files.readAllBytes(marker),Charsets.ISO_8859_1).contains(hash))
        a.revoke()
        val reopened=archive(root)
        assertEquals(listOf(recorded),reopened.recoverImportAsr(auto,hash).queue!!.ids)
        assertFalse(Files.exists(marker))
        assertEquals(listOf(recorded),reopened.recoverImportAsr(auto,hash).queue!!.ids)
    }
    @Test fun manualQueueDefersAndMarkerSurvives(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val first=id(a.import(source(1)))
        val second=id(a.importWithAsrIntent(source(2),hash))
        val q=PendingAsrQueue(hash,listOf(first));a.saveAsrQueue(q)
        val d=a.recoverImportAsr(auto,hash)
        assertTrue(d.deferred);assertEquals(q,d.queue)
        a.clearAsrQueue()
        assertEquals(listOf(second),a.recoverImportAsr(auto,hash).queue!!.ids)
    }
    @Test fun replayAfterQueueCommitAndExplicitClearDoNotResurrect(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val first=id(a.importWithAsrIntent(source(1),hash))
        a.saveAsrQueue(PendingAsrQueue(hash,listOf(first),automatic=true))
        assertEquals(listOf(first),a.recoverImportAsr(auto,hash).queue!!.ids)
        val second=id(a.importWithAsrIntent(source(2),hash))
        a.saveAsrQueue(PendingAsrQueue(hash,listOf(first,second),automatic=true))
        a.clearAsrQueue()
        assertNull(a.recoverImportAsr(auto,hash).queue)
    }
    @Test fun manualAndOldRecordsAreNotInferred(){
        val a=archive(folder.newFolder().toPath())
        a.import(source(1))
        val second=id(a.importWithAsrIntent(source(2),hash))
        assertNull(a.recoverImportAsr(AutoAsrPolicy(),hash).queue)
        assertEquals(listOf(second),a.recoverImportAsr(auto,hash).queue!!.ids)
    }
    @Test fun tamperedIntentFailsClosed(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val record=id(a.importWithAsrIntent(source(1),hash))
        val file=root.resolve(record.toString()).resolve("asr-intent.enc")
        val bytes=Files.readAllBytes(file);bytes[25]=(bytes[25].toInt() xor 1).toByte();Files.write(file,bytes)
        assertThrows(Exception::class.java){a.recoverImportAsr(auto,hash)}
        assertNull(a.pendingAsrQueue());assertEquals(1,a.list().size)
    }
    @Test fun exactDuplicateDoesNotCreateIntentAndUsesOneRead(){
        val a=archive(folder.newFolder().toPath())
        val first=id(a.import(source(1)))
        var opens=0
        val duplicate=AudioSource("different.mp3",1){opens++;ByteArrayInputStream(byteArrayOf(1))}
        assertEquals(first,(a.importWithAsrIntent(duplicate,hash) as ImportResult.Duplicate).existing.id)
        assertEquals(1,opens);assertNull(a.recoverImportAsr(auto,hash).queue)
    }
    @Test fun damagedQueueDoesNotBlockCatalogOrOrdinaryImport(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val first=id(a.import(source(1)))
        a.saveAsrQueue(PendingAsrQueue(hash,listOf(first)))
        val file=root.resolve("asr-queue.enc")
        val bytes=Files.readAllBytes(file);bytes[25]=(bytes[25].toInt() xor 1).toByte();Files.write(file,bytes)
        assertEquals(AsrRecoveryState.Unavailable,a.inspectImportAsr(auto,hash))
        assertEquals(AsrRecoveryState.Unavailable,a.inspectPendingAsr())
        assertEquals(1,a.list().size)
        a.import(source(2))
        assertEquals(2,a.list().size)
        assertArrayEquals(bytes,Files.readAllBytes(file))
    }
    @Test fun damagedMarkerPreservesQueueAndAudio(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val first=id(a.importWithAsrIntent(source(1),hash))
        val marker=root.resolve(first.toString()).resolve("asr-intent.enc")
        val bytes=Files.readAllBytes(marker);bytes[25]=(bytes[25].toInt() xor 1).toByte();Files.write(marker,bytes)
        assertEquals(AsrRecoveryState.Unavailable,a.inspectImportAsr(auto,hash))
        assertNull(a.pendingAsrQueue())
        assertEquals(first,a.list().single().id)
        assertArrayEquals(bytes,Files.readAllBytes(marker))
    }
    @Test fun retryAfterRestoringAuthenticatedQueue(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val first=id(a.import(source(1)))
        val q=PendingAsrQueue(hash,listOf(first))
        a.saveAsrQueue(q)
        val file=root.resolve("asr-queue.enc")
        val good=Files.readAllBytes(file)
        Files.write(file,byteArrayOf(1))
        assertEquals(AsrRecoveryState.Unavailable,a.inspectImportAsr(auto,hash))
        Files.write(file,good)
        assertEquals(AsrRecoveryState.Ready(q,false),a.inspectImportAsr(auto,hash))
    }
    @Test fun recoveryNeverConvertsRevocationToUnavailable(){
        val a=archive(folder.newFolder().toPath());a.revoke()
        assertThrows(SecurityException::class.java){a.inspectImportAsr(auto,hash)}
        assertThrows(SecurityException::class.java){a.inspectPendingAsr()}
    }
    @Test fun validEmptyAndUnknownAreDistinct(){
        val a=archive(folder.newFolder().toPath())
        assertEquals(AsrRecoveryState.Ready(null,false),a.inspectImportAsr(auto,hash))
        assertEquals(AsrRecoveryState.Ready(null,false),a.inspectPendingAsr())
    }
    @Test fun sortedSnapshotReusedAndInvalidatedOnImport(){
        val a=archive(folder.newFolder().toPath())
        a.import(source(1))
        val first=a.list()
        assertSame(first,a.list())
        a.import(source(2))
        assertNotSame(first,a.list())
        assertEquals(1,first.size)
        assertEquals(2,a.list().size)
    }
    @Test fun cancelledCatalogLoadDoesNotPublishPartialIndex(){
        val root=folder.newFolder().toPath()
        val a=archive(root);a.import(source(1));a.import(source(2))
        val store=EncryptedArchiveStore(root,key)
        var calls=0
        assertThrows(java.util.concurrent.CancellationException::class.java){
            store.listGuarded{if(++calls==3)throw java.util.concurrent.CancellationException()}
        }
        assertEquals(2,store.list().size)
    }
    @Test fun diagnosticSeparatesMissingAndVerifiedAudio(){
        val a=archive(folder.newFolder().toPath())
        a.import(source(1));a.importWithAsrIntent(source(2),hash)
        val quick=a.diagnoseAsr(false)
        assertEquals(2,quick.records);assertEquals(1,quick.intents)
        assertEquals(0,quick.audioVerified);assertFalse(quick.fullAudio)
        val full=a.diagnoseAsr(true)
        assertEquals(2,full.audioVerified);assertEquals(0,full.audioFailures)
    }
    @Test fun diagnosticDetectsAudioTamperWithoutChangingBytes(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val first=id(a.import(source(1)))
        val file=root.resolve(first.toString()).resolve("audio.enc")
        val bytes=Files.readAllBytes(file);bytes[25]=(bytes[25].toInt() xor 1).toByte();Files.write(file,bytes)
        assertEquals(1,a.diagnoseAsr(true).audioFailures)
        assertArrayEquals(bytes,Files.readAllBytes(file))
    }
    @Test fun diagnosticCancellationPropagates(){
        val a=archive(folder.newFolder().toPath())
        a.import(source(1))
        assertThrows(java.util.concurrent.CancellationException::class.java){a.diagnoseAsr(true,{true})}
    }
    @Test fun quarantineRefusesValidOrMissingQueue(){
        val a=archive(folder.newFolder().toPath())
        val first=id(a.import(source(1)))
        assertFalse(a.quarantineUnavailableQueue())
        val q=PendingAsrQueue(hash,listOf(first));a.saveAsrQueue(q)
        assertFalse(a.quarantineUnavailableQueue())
        assertEquals(q,a.pendingAsrQueue())
    }
    @Test fun quarantinePreservesExactCiphertextAndRecoversIntents(){
        val root=folder.newFolder().toPath();val a=archive(root)
        val first=id(a.importWithAsrIntent(source(1),hash))
        a.saveAsrQueue(PendingAsrQueue(hash,listOf(first),automatic=true))
        val file=root.resolve("asr-queue.enc")
        val bytes=Files.readAllBytes(file);bytes[25]=(bytes[25].toInt() xor 1).toByte();Files.write(file,bytes)
        assertEquals(ArchiveAsrDiagnostic.QueueState.UNAVAILABLE,a.diagnoseAsr(false).queueState)
        assertTrue(a.quarantineUnavailableQueue());assertFalse(Files.exists(file))
        Files.newDirectoryStream(root,"asr-queue-quarantine-*.enc").use{files->
            assertArrayEquals(bytes,Files.readAllBytes(files.single()))
        }
        assertEquals(listOf(first),a.recoverImportAsr(auto,hash).queue!!.ids)
        assertEquals(first,a.list().single().id)
    }
    @Test fun diagnosticAndQuarantineRequireAuthorization(){
        val a=archive(folder.newFolder().toPath());a.revoke()
        assertThrows(SecurityException::class.java){a.diagnoseAsr(false)}
        assertThrows(SecurityException::class.java){a.quarantineUnavailableQueue()}
    }
    @Test fun repeatedPhraseTokensKeepExactPhraseRanking(){
        val a=archive(folder.newFolder().toPath())
        val first=id(a.import(source(1)))
        val model=AsrModel("fixture","1","test","test-only",hash,1)
        a.saveTranscript(first,LocalTranscript(model,listOf(
            TranscriptSegment(0,1,"да нет да"),
            TranscriptSegment(2,3,"да да нет"),
            TranscriptSegment(4,5,"да да да"))))
        val hits=a.searchTranscripts("да да нет",TranscriptSearchFilter(phraseOnly=true))
        assertEquals(listOf("да да нет"),hits.map{it.text})
        assertEquals(3,a.searchTranscripts("да").size)
    }
    @Test fun equalSizeDifferentContentStillImports(){
        val a=archive(folder.newFolder().toPath())
        a.import(source(1))
        var opens=0
        val second=id(a.importWithAsrIntent(AudioSource("second.mp3",1){opens++;ByteArrayInputStream(byteArrayOf(2))},hash))
        assertEquals(2,opens);assertEquals(2,a.list().size)
        assertEquals(listOf(second),a.recoverImportAsr(auto,hash).queue!!.ids)
    }
}
