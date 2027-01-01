// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.KeyGenerator
import javax.crypto.spec.SecretKeySpec

class AudioNavigationTest{
    @get:Rule val folder=TemporaryFolder()
    private val record=ArchiveRecording(UUID.randomUUID(),"test.wav",100,"a".repeat(64),100,null)
    private val draft=AudioBookmarkDraft(100,"private fixture")
    private fun saved()=AudioBookmarks.update(emptyList(),record,null,draft)
    private fun wav(samples:ShortArray,channels:Int=1):ByteArray{
        val bytes=samples.size*2
        return ByteBuffer.allocate(44+bytes).order(ByteOrder.LITTLE_ENDIAN).apply{
            put("RIFF".toByteArray());putInt(36+bytes);put("WAVEfmt ".toByteArray());putInt(16)
            putShort(1);putShort(channels.toShort());putInt(8000);putInt(16000*channels)
            putShort((channels*2).toShort());putShort(16);put("data".toByteArray());putInt(bytes)
            samples.forEach{putShort(it)}
        }.array()
    }
    private fun source(bytes:ByteArray)=object:SeekableAudio{
        override val size=bytes.size.toLong()
        override fun readAt(position:Long,destination:ByteArray,offset:Int,length:Int):Int{
            if(position>=size)return -1
            val n=minOf(length,7,(size-position).toInt())
            bytes.copyInto(destination,offset,position.toInt(),position.toInt()+n);return n
        }
        override fun close(){}
    }
    @Test fun bookmarkCreateAndNoOp(){
        val rows=saved();assertEquals(draft.name,rows.single().name)
        assertEquals(rows,AudioBookmarks.update(rows,record,rows.single(),draft))
    }
    @Test fun editRevisionAndStale(){
        val old=saved();val next=AudioBookmarks.update(old,record,old.single(),draft.copy(name="new"))
        assertEquals(old.single().id,next.single().id);assertNotEquals(old.single().revision,next.single().revision)
        assertThrows(IllegalArgumentException::class.java){AudioBookmarks.update(next,record,old.single(),null)}
    }
    @Test fun exactAudioIdentity(){
        val rows=saved()
        assertTrue(AudioBookmarks.forRecord(rows,record.copy(sha256="b".repeat(64))).isEmpty())
        assertThrows(IllegalArgumentException::class.java){AudioBookmarks.update(rows,record.copy(id=UUID.randomUUID()),rows.single(),null)}
    }
    @Test fun deletion(){val rows=saved();assertTrue(AudioBookmarks.update(rows,record,rows.single(),null).isEmpty())}
    @Test fun invalidDrafts(){
        assertThrows(IllegalArgumentException::class.java){AudioBookmarkDraft(-1,"x")}
        assertThrows(IllegalArgumentException::class.java){AudioBookmarkDraft(0," ")}
        assertThrows(IllegalArgumentException::class.java){AudioBookmarkDraft(0,"я".repeat(65))}
    }
    @Test fun boundsAndSort(){
        val rows=List(AudioBookmarks.MAX_PER_RECORD){i->AudioBookmark(UUID.randomUUID(),UUID.randomUUID(),record.id,record.sha256,i.toLong(),"n")}
        assertEquals(rows,AudioBookmarks.forRecord(rows.reversed(),record))
        assertThrows(IllegalArgumentException::class.java){AudioBookmarks.update(rows,record,null,draft)}
    }
    @Test fun codecStrict(){
        val rows=saved();val out=ByteArrayOutputStream();AudioBookmarkCodec.write(rows,out){}
        assertEquals(rows,AudioBookmarkCodec.read(ByteArrayInputStream(out.toByteArray())){})
        assertThrows(Exception::class.java){AudioBookmarkCodec.read(ByteArrayInputStream(out.toByteArray()+byteArrayOf(1))){}}
    }
    private fun layout(source: SeekableAudio, guard: () -> Unit = {}) =
        PcmWav.layout(source, DecodedAudioLimits.MAX_PCM_BYTES, guard)

    @Test fun stereoLayout(){
        val header=layout(source(wav(ShortArray(1600),2)))
        assertEquals(2,header.channels)
        assertEquals(4,header.align)
        assertEquals(3200L,header.dataSize)
    }
    @Test fun scanLimits(){
        assertFalse(DecodedAudioLimits.supportedDuration(0))
        assertTrue(DecodedAudioLimits.supportedDuration(7200000))
        assertFalse(DecodedAudioLimits.supportedDuration(7200001))
        assertEquals(536870912L,DecodedAudioLimits.MAX_PCM_BYTES)
    }
    @Test fun truncatedAndUnsupported(){
        val bytes=wav(ShortArray(800))
        assertThrows(Exception::class.java){layout(source(bytes.copyOf(bytes.size-1)))}
        bytes[20]=3
        assertThrows(IllegalArgumentException::class.java){layout(source(bytes))}
    }
    @Test fun cancellation(){
        assertThrows(CancellationException::class.java){layout(source(wav(ShortArray(800)))){throw CancellationException()}}
    }
    @Test fun encryptedRoundtripAndRevoke(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val root=folder.newFolder().toPath()
        fun archive()=AuthorizedArchive(EncryptedArchiveStore(root,key),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val a=archive();val bytes=wav(ShortArray(800){100})
        val rec=(a.import(AudioSource("test.wav"){ByteArrayInputStream(bytes)}) as ImportResult.Added).recording
        val rows=a.updateAudioBookmark(rec,null,draft)
        assertEquals(rows,archive().audioBookmarks(rec))
        assertFalse(String(Files.readAllBytes(root.resolve("audio-bookmarks.enc")),Charsets.UTF_8).contains(draft.name))
        assertEquals(1600L, a.withRecordingAudio(rec) { src, check -> layout(src,check).dataSize })
        a.revoke();assertThrows(SecurityException::class.java){a.audioBookmarks(rec)}
        assertThrows(SecurityException::class.java){a.withRecordingAudio(rec) { _,_ -> fail() }}
    }
    @Test fun backupRoundtrip(){
        val key=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
        val a=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key),ArchiveSessionPolicy({0L}).apply{authenticated()})
        val rec=(a.import(AudioSource("test.wav"){ByteArrayInputStream(wav(ShortArray(800)))}) as ImportResult.Added).recording
        val rows=a.updateAudioBookmark(rec,null,draft);val password="backup-fixture-password".toCharArray()
        val bytes=ByteArrayOutputStream().also{a.exportBackup(it,password)}.toByteArray()
        val parent=folder.newFolder().toPath();val staged=ArchiveBackup.stage(ByteArrayInputStream(bytes),password,parent)
        try{
            ArchiveBackup.validateStaged(staged,password)
            val raw=PasswordKeyEnvelope.unwrap(password,staged.passwordEnvelope)
            val restored=try{AuthorizedArchive(EncryptedArchiveStore(staged.directory,SecretKeySpec(raw,"AES")),
                ArchiveSessionPolicy({0L}).apply{authenticated()})}finally{raw.fill(0)}
            assertEquals(rows,restored.audioBookmarks(rec));restored.revoke()
        }finally{ArchiveGenerationLayout.discardStaging(parent,staged.directory)}
    }
    @Test fun missingLedgerAllowed(){
        assertTrue(ArchiveBackup.allowed("audio-bookmarks.enc"))
        assertFalse(ArchiveBackup.allowed(".audio-bookmarks-test.part"))
    }
    @Test fun malformedDataAlignment(){
        val bytes=wav(ShortArray(800),2)
        bytes[40]=1;bytes[41]=0;bytes[42]=0;bytes[43]=0
        assertThrows(Exception::class.java){layout(source(bytes))}
    }
}
