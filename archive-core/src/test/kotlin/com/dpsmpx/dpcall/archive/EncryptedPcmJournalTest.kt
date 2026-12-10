// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EncryptedPcmJournalTest {
    @get:Rule val folder=TemporaryFolder()
    private fun key()=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
    private fun frame(direction:PcmDirection=PcmDirection.LOCAL,t:Long=0)=PcmFrame(direction,t,16000,1,160,320)
    private fun bytes()=ByteArray(320){42}
    @Test fun pushWriterMatchesExistingChunkReader(){
        val k=key();val context="fixture".toByteArray()
        val clear=ByteArray(140000){(it%251).toByte()}
        val cipher=ByteArrayOutputStream()
        ChunkEncryptingOutput(cipher,k,context).use{
            it.write(clear,0,1);it.write(clear,1,clear.size-1);it.finish()
        }
        val out=ByteArrayOutputStream()
        AuthenticatedChunks.decrypt(ByteArrayInputStream(cipher.toByteArray()),out,k,context)
        assertArrayEquals(clear,out.toByteArray())
    }
    @Test fun closeWithoutFinishIsTruncated(){
        val k=key();val ctx=byteArrayOf(1);val cipher=ByteArrayOutputStream()
        ChunkEncryptingOutput(cipher,k,ctx).use{it.write(ByteArray(70000))}
        assertThrows(IOException::class.java){
            AuthenticatedChunks.decrypt(ByteArrayInputStream(cipher.toByteArray()),ByteArrayOutputStream(),k,ctx)
        }
    }
    @Test fun encryptedJournalRoundTripAndFooter(){
        val root=folder.newFolder().toPath();val k=key()
        val j=EncryptedPcmJournal.open(root,k,{true})
        j.use{
            it.append(frame(),bytes());it.append(frame(PcmDirection.REMOTE,1),bytes())
            assertEquals(1,EncryptedPcmJournal.interruptedCount(root))
            val path=it.finish(3){true}
            assertEquals(0,EncryptedPcmJournal.interruptedCount(root))
            assertFalse(Files.readAllBytes(path).asList().windowed(32).any{w->w.all{v->v==42.toByte()}})
        }
        val out=ByteArrayOutputStream()
        EncryptedPcmJournal.copyVerified(root,j.id,k,out){}
        DataInputStream(ByteArrayInputStream(out.toByteArray())).use{
            assertEquals(EncryptedPcmJournal.FORMAT,it.readInt());assertEquals(1,it.readInt())
            repeat(2){index->
                assertEquals(index,it.readUnsignedByte());assertEquals(index.toLong(),it.readLong())
                assertEquals(16000,it.readInt());assertEquals(1,it.readInt());assertEquals(160,it.readInt())
                assertEquals(320,it.readInt());val pcm=ByteArray(320);it.readFully(pcm);assertArrayEquals(bytes(),pcm)
            }
            assertEquals(255,it.readUnsignedByte());assertEquals(1L,it.readLong());assertEquals(1L,it.readLong())
            assertEquals(3L,it.readLong());assertEquals(-1,it.read())
        }
    }
    @Test fun revokedCaptureAndCommitNeverPublish(){
        val root=folder.newFolder().toPath();val k=key();var consent=true
        val j=EncryptedPcmJournal.open(root,k,{consent})
        j.append(frame(),bytes());consent=false
        assertThrows(SecurityException::class.java){j.append(frame(t=1),bytes())}
        consent=true
        EncryptedPcmJournal.open(root,k,{consent}).use{
            it.append(frame(),bytes())
            assertThrows(SecurityException::class.java){it.finish(0){false}}
        }
        Files.newDirectoryStream(root).use{assertFalse(it.iterator().hasNext())}
    }
    @Test fun normalStopUsesSeparateCommitGate(){
        val root=folder.newFolder().toPath();var consent=true
        EncryptedPcmJournal.open(root,key(),{consent}).use{
            it.append(frame(),bytes());consent=false
            assertTrue(Files.isRegularFile(it.finish(0){true}))
        }
    }
    @Test fun storageLimitAndEmptyFailClosed(){
        val root=folder.newFolder().toPath();val k=key()
        EncryptedPcmJournal.open(root,k,{true},maxBytes=128).use{
            assertThrows(IOException::class.java){it.append(frame(),bytes())}
        }
        var space=true
        EncryptedPcmJournal.open(root,k,{true},reserveAvailable={space}).use{
            space=false;assertThrows(IOException::class.java){it.append(frame(),bytes())}
        }
        EncryptedPcmJournal.open(root,k,{true}).use{
            assertThrows(IOException::class.java){it.finish(0){true}}
        }
        Files.newDirectoryStream(root).use{assertFalse(it.iterator().hasNext())}
    }
    @Test fun drainIsBoundedAndWipesScratch(){
        val root=folder.newFolder().toPath();val b=PcmCaptureBuffer();val s=b.open()
        repeat(3){assertEquals(PcmOffer.ACCEPTED,b.offer(s,PcmDirection.LOCAL,it.toLong(),16000,1,160,ByteBuffer.wrap(bytes())))}
        EncryptedPcmJournal.open(root,key(),{true}).use{
            val scratch=ByteArray(4096){99.toByte()}
            assertEquals(2,it.drain(b,s,PcmDirection.LOCAL,scratch,2));assertTrue(scratch.all{v->v==0.toByte()})
            assertEquals(1,it.drain(b,s,PcmDirection.LOCAL,scratch))
            b.close(s);assertTrue(Files.isRegularFile(it.finish(0){true}))
        }
    }
    @Test fun tamperingAndWrongIdentityReject(){
        val root=folder.newFolder().toPath();val k=key()
        val j=EncryptedPcmJournal.open(root,k,{true})
        val path=j.use{it.append(frame(),bytes());it.finish(0){true}}
        val wrong=java.util.UUID.randomUUID()
        Files.copy(path,root.resolve("$wrong.pcm.enc"))
        assertThrows(Exception::class.java){EncryptedPcmJournal.copyVerified(root,wrong,k,ByteArrayOutputStream()){}}
        val damaged=Files.readAllBytes(path);damaged[damaged.lastIndex]=(damaged.last().toInt() xor 1).toByte()
        Files.write(path,damaged)
        assertThrows(Exception::class.java){EncryptedPcmJournal.copyVerified(root,j.id,k,ByteArrayOutputStream()){}}
    }
}
