// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.nio.ByteBuffer
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecordingPumpTest {
    @get:Rule val folder=TemporaryFolder()
    private fun offer(p:RecordingPump,d:PcmDirection=PcmDirection.LOCAL,t:Long=0)=
        p.offer(d,t,16000,1,160,ByteBuffer.wrap(ByteArray(320){42}))
    private fun store()=PendingRecordings(folder.newFolder().toPath(),
        KeyGenerator.getInstance("AES").apply{init(256)}.generateKey())
    @Test fun leaseRejectsMissingExpiredAndFutureGrant(){
        var now=100L
        val l=CaptureLease{now}
        assertFalse(l.allowed());assertFalse(l.grant(101))
        assertTrue(l.grant(100));assertTrue(l.allowed())
        now=8100;assertFalse(l.allowed());assertFalse(l.grant(now))
    }
    @Test fun renewalMustAdvanceAndCannotResurrect(){
        var now=100L;val l=CaptureLease{now}
        assertTrue(l.grant(now));assertFalse(l.grant(now))
        now=2000;assertTrue(l.grant(now))
        now=9999;assertTrue(l.allowed())
        l.revoke();assertFalse(l.allowed());assertFalse(l.grant(now))
    }
    @Test fun clockRollbackRevokes(){
        var now=100L;val l=CaptureLease{now}
        l.grant(now);now=99;assertFalse(l.allowed());now=200;assertFalse(l.grant(now))
    }
    @Test fun workerConnectsBothLanesToEncryptedPendingStore(){
        val p=store();val l=CaptureLease{0L};l.grant(0)
        val id=RecordingPump(p.prepare({},l::allowed,{0L}),l).use{
            assertEquals(PcmOffer.ACCEPTED,offer(it))
            assertEquals(PcmOffer.ACCEPTED,offer(it,PcmDirection.REMOTE))
            assertEquals(2,it.pump());assertEquals(2L,it.writtenFrames())
            it.finish()
        }
        assertEquals(listOf(id),p.ids{})
        assertEquals(1L,p.source(id,PcmDirection.LOCAL){}.first.localFrames)
        assertEquals(1L,p.source(id,PcmDirection.REMOTE){}.first.remoteFrames)
    }
    @Test fun revokeDiscardsQueuedFramesButRetainsCommittedAudio(){
        val p=store();val l=CaptureLease{0L};l.grant(0)
        val id=RecordingPump(p.prepare({},l::allowed,{0L}),l).use{
            offer(it);it.pump()
            offer(it,t=1);offer(it,PcmDirection.REMOTE,1)
            it.revoke()
            assertEquals(PcmOffer.INACTIVE,offer(it));assertEquals(0,it.pump())
            assertEquals(2L,it.droppedFrames());it.finish()
        }
        val info=p.source(id,PcmDirection.LOCAL){}.first
        assertEquals(1L,info.localFrames);assertEquals(0L,info.remoteFrames);assertEquals(2L,info.droppedFrames)
    }
    @Test fun muteStopsSessionAndNoResumeWithoutNewAgreement(){
        val p=store();val l=CaptureLease{0L};l.grant(0)
        RecordingPump(p.prepare({},l::allowed,{0L}),l).use{
            offer(it);it.setMuted(PcmDirection.LOCAL,true);it.setMuted(PcmDirection.LOCAL,false)
            assertEquals(PcmOffer.INACTIVE,offer(it));assertEquals(0,it.pump())
            assertEquals(1L,it.droppedFrames())
        }
        assertTrue(p.ids{}.isEmpty())
    }
    @Test fun expiredLeasePreventsQueuedWrite(){
        val p=store();var now=0L;val l=CaptureLease{now};l.grant(0)
        RecordingPump(p.prepare({},l::allowed,{now}),l).use{
            offer(it);now=8000
            assertEquals(0,it.pump());assertEquals(1L,it.droppedFrames())
            assertEquals(PcmOffer.INACTIVE,offer(it))
        }
        assertTrue(p.ids{}.isEmpty())
    }
}
