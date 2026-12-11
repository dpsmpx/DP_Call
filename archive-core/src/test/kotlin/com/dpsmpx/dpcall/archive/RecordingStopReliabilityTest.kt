// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.nio.ByteBuffer
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecordingStopReliabilityTest {
    @get:Rule val folder=TemporaryFolder()
    private fun key()=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()
    private val frame=PcmFrame(PcmDirection.LOCAL,0,16000,1,160,320)
    private fun offer(p:RecordingPump,d:PcmDirection=PcmDirection.LOCAL,t:Long=0)=
        p.offer(d,t,16000,1,160,ByteBuffer.wrap(ByteArray(320){42}))
    @Test fun durationGateRejectsNativeOffersBeforeWorkerTick(){
        var now=0L
        val l=CaptureLease{now};l.grant(now)
        val p=PendingRecordings(folder.newFolder().toPath(),key())
        RecordingPump(p.prepare({},l::allowed,{now},1000),l).use{
            assertEquals(PcmOffer.ACCEPTED,offer(it));it.pump()
            now=1000
            assertFalse(it.isAccepting());assertEquals(PcmOffer.INACTIVE,offer(it))
            assertEquals(0,it.pump());it.finish()
        }
        assertEquals(1,p.ids{}.size)
    }
    @Test fun revokeBetweenPollAndAppendPreservesEarlierFrames(){
        val root=folder.newFolder().toPath();val k=key()
        var allowed=true;var stopOnSpace=false
        val j=EncryptedPcmJournal.open(root,k,{allowed},reserveAvailable={
            if(stopOnSpace)allowed=false
            true
        })
        val b=PcmCaptureBuffer();val s=b.open()
        val scratch=ByteArray(4096){99}
        j.use{
            it.append(frame,ByteArray(320))
            b.offer(s,PcmDirection.LOCAL,1,16000,1,160,ByteBuffer.wrap(ByteArray(320)))
            stopOnSpace=true
            assertEquals(0,it.drain(b,s,PcmDirection.LOCAL,scratch))
            assertEquals(1L,s.droppedFrames());assertTrue(scratch.all{v->v==0.toByte()})
            b.close(s)
            it.finish(s.droppedFrames()){true}
        }
        val info=PcmJournalWav.source(root,j.id,k,PcmDirection.LOCAL){}.first
        assertEquals(1L,info.localFrames);assertEquals(1L,info.droppedFrames)
    }
    @Test fun expiredConsentInDrainDoesNotDeleteEarlierAudio(){
        val root=folder.newFolder().toPath();val k=key();var consent=true
        val b=PcmCaptureBuffer();val s=b.open()
        val j=EncryptedPcmJournal.open(root,k,{consent})
        j.use{
            it.append(frame,ByteArray(320))
            b.offer(s,PcmDirection.LOCAL,1,16000,1,160,ByteBuffer.wrap(ByteArray(320)))
            consent=false
            assertEquals(0,it.drain(b,s,PcmDirection.LOCAL,ByteArray(4096)))
            b.close(s);it.finish(s.droppedFrames()){true}
        }
        assertEquals(1L,PcmJournalWav.source(root,j.id,k,PcmDirection.LOCAL){}.first.localFrames)
    }
    @Test fun diskFailureDuringDrainStillAborts(){
        val root=folder.newFolder().toPath();val k=key();var space=true
        val b=PcmCaptureBuffer();val s=b.open()
        EncryptedPcmJournal.open(root,k,{true},reserveAvailable={space}).use{
            it.append(frame,ByteArray(320))
            b.offer(s,PcmDirection.LOCAL,1,16000,1,160,ByteBuffer.wrap(ByteArray(320)))
            space=false
            assertThrows(java.io.IOException::class.java){it.drain(b,s,PcmDirection.LOCAL,ByteArray(4096))}
        }
        assertEquals(0,EncryptedPcmJournal.interruptedCount(root))
    }
    @Test fun choicesBoundedAndDefaultValidated(){
        assertEquals(15,RecordingLimits.DEFAULT_MINUTES)
        assertEquals(900_000L,RecordingLimits.durationMs(15))
        assertEquals(3_600_000L,RecordingLimits.durationMs(60))
        assertEquals(15,RecordingLimits.normalize(-1))
        assertThrows(IllegalArgumentException::class.java){RecordingLimits.durationMs(0)}
    }
    @Test fun bothTracksImportAndRetry(){
        val policy=ArchiveSessionPolicy({0L});policy.authenticated()
        val a=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key()),policy)
        val id=a.prepareRecording({true},{0L}).use{
            it.append(frame,ByteArray(320){1})
            it.append(frame.copy(direction=PcmDirection.REMOTE),ByteArray(320){2})
            it.finish(0)
        }
        assertTrue(a.importPendingBoth(id).all{it is ImportResult.Added})
        assertTrue(a.importPendingBoth(id).all{it is ImportResult.Duplicate})
        assertEquals(listOf(id),a.pendingRecordingIds())
    }
    @Test fun bothTracksCancelledBeforeImport(){
        val policy=ArchiveSessionPolicy({0L});policy.authenticated()
        val a=AuthorizedArchive(EncryptedArchiveStore(folder.newFolder().toPath(),key()),policy)
        val id=a.prepareRecording({true},{0L}).use{
            it.append(frame,ByteArray(320));it.finish(0)
        }
        assertThrows(java.util.concurrent.CancellationException::class.java){a.importPendingBoth(id){true}}
        assertTrue(a.list().isEmpty());assertEquals(listOf(id),a.pendingRecordingIds())
    }
}
