// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PcmJournalWavTest {
    @get:Rule val folder=TemporaryFolder()
    private fun key()=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
    private fun frame(d:PcmDirection,t:Long,rate:Int=16000,channels:Int=1,n:Int=160)=
        PcmFrame(d,t,rate,channels,n,n*channels*2)
    private fun pcm(f:PcmFrame,s:Short)=ByteBuffer.allocate(f.bytes).order(ByteOrder.LITTLE_ENDIAN).apply{
        repeat(f.frames*f.channels){putShort(s)}
    }.array()
    private fun fixture(root:java.nio.file.Path,k:SecretKey):UUID {
        val j=EncryptedPcmJournal.open(root,k,{true})
        j.use{
            val remote=frame(PcmDirection.REMOTE,20_000_000)
            val local=frame(PcmDirection.LOCAL,0)
            it.append(remote,pcm(remote,200));it.append(local,pcm(local,100))
            it.finish(2){true}
        }
        return j.id
    }
    private fun samples(wav:ByteArray):List<Short>{
        val b=ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF",String(wav.copyOfRange(0,4),Charsets.US_ASCII))
        assertEquals(wav.size-8,b.getInt(4));assertEquals(16000,b.getInt(24))
        assertEquals(wav.size-44,b.getInt(40))
        b.position(44)
        return List((wav.size-44)/2){b.short}
    }
    @Test fun independentLanesShareTimelineAndPreserveGaps(){
        val root=folder.newFolder().toPath();val k=key();val id=fixture(root,k)
        val (info,local)=PcmJournalWav.source(root,id,k,PcmDirection.LOCAL){}
        val (_,remote)=PcmJournalWav.source(root,id,k,PcmDirection.REMOTE){}
        assertEquals(PcmJournalInfo(1,1,2,30),info)
        val l=samples(local.open().use{it.readBytes()});val r=samples(remote.open().use{it.readBytes()})
        assertEquals(480,l.size);assertEquals(480,r.size)
        assertTrue(l.take(160).all{it==100.toShort()});assertTrue(l.drop(160).all{it==0.toShort()})
        assertTrue(r.take(320).all{it==0.toShort()});assertTrue(r.drop(320).all{it==200.toShort()})
    }
    @Test fun conversionHandlesRateChangeStereoAndOverlap(){
        val root=folder.newFolder().toPath();val k=key();val j=EncryptedPcmJournal.open(root,k,{true})
        j.use{
            val f=frame(PcmDirection.LOCAL,0,48000,2,480)
            val g=frame(PcmDirection.LOCAL,5_000_000,8000,1,80)
            it.append(f,pcm(f,300));it.append(g,pcm(g,400));it.finish(0){true}
        }
        val s=samples(PcmJournalWav.source(root,j.id,k,PcmDirection.LOCAL){}.second.open().use{it.readBytes()})
        assertEquals(240,s.size);assertTrue(s.take(160).all{it==300.toShort()})
        assertTrue(s.drop(160).all{it==400.toShort()})
        assertThrows(IOException::class.java){PcmJournalWav.source(root,j.id,k,PcmDirection.REMOTE){}}
    }
    @Test fun corruptFinalMarkerRejectedBeforeSource(){
        val root=folder.newFolder().toPath();val k=key();val id=fixture(root,k)
        val path=root.resolve("$id.pcm.enc")
        val b=Files.readAllBytes(path);Files.write(path,b.copyOf(b.size-1))
        assertThrows(Exception::class.java){PcmJournalWav.source(root,id,k,PcmDirection.LOCAL){}}
    }
    @Test fun excessiveTimelineRejected(){
        val root=folder.newFolder().toPath();val k=key();val j=EncryptedPcmJournal.open(root,k,{true})
        j.use{
            val f=frame(PcmDirection.LOCAL,0);val g=frame(PcmDirection.REMOTE,20_000_000_000_000)
            it.append(f,pcm(f,1));it.append(g,pcm(g,2));it.finish(0){true}
        }
        assertThrows(IOException::class.java){PcmJournalWav.source(root,j.id,k,PcmDirection.LOCAL){}}
    }
    @Test fun guardedArchiveImportIsAtomicAndDeduplicated(){
        val root=folder.newFolder().toPath();val k=key();val id=fixture(root,k)
        val session=ArchiveSessionPolicy({0L})
        val archive=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key()),session)
        assertThrows(SecurityException::class.java){archive.importPcmJournal(root,id,k,PcmDirection.LOCAL)}
        session.authenticated()
        val result=archive.importPcmJournal(root,id,k,PcmDirection.LOCAL).second as ImportResult.Added
        val out=java.io.ByteArrayOutputStream();archive.copyVerified(result.recording.id,out)
        assertEquals(480,samples(out.toByteArray()).size)
        assertTrue(archive.importPcmJournal(root,id,k,PcmDirection.LOCAL).second is ImportResult.Duplicate)
        assertTrue(Files.isRegularFile(root.resolve("$id.pcm.enc")))
    }
    @Test fun cancellationAndRevocationPreventPublication(){
        val root=folder.newFolder().toPath();val k=key();val id=fixture(root,k)
        val session=ArchiveSessionPolicy({0L});session.authenticated()
        val archive=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key()),session)
        assertThrows(java.util.concurrent.CancellationException::class.java){
            archive.importPcmJournal(root,id,k,PcmDirection.LOCAL){true}
        }
        assertTrue(archive.list().isEmpty())
        val source=PcmJournalWav.source(root,id,k,PcmDirection.LOCAL){if(!session.isAuthorized())throw SecurityException()}.second
        source.open().use{session.revoke();assertThrows(SecurityException::class.java){it.read()}}
    }
    @Test fun secondPassChecksAuthenticationAgain(){
        val root=folder.newFolder().toPath();val k=key();val id=fixture(root,k)
        val source=PcmJournalWav.source(root,id,k,PcmDirection.LOCAL){}.second
        val path=root.resolve("$id.pcm.enc");val b=Files.readAllBytes(path)
        Files.write(path,b.copyOf(b.size-1))
        assertThrows(Exception::class.java){source.open().use{it.readBytes()}}
    }
}
