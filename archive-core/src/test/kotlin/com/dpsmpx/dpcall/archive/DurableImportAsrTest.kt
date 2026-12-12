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
    @Test fun equalSizeDifferentContentStillImports(){
        val a=archive(folder.newFolder().toPath())
        a.import(source(1))
        var opens=0
        val second=id(a.importWithAsrIntent(AudioSource("second.mp3",1){opens++;ByteArrayInputStream(byteArrayOf(2))},hash))
        assertEquals(2,opens);assertEquals(2,a.list().size)
        assertEquals(listOf(second),a.recoverImportAsr(auto,hash).queue!!.ids)
    }
}
