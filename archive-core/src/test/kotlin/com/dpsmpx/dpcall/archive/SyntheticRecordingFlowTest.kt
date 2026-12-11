// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.nio.ByteBuffer
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Virtual monotonic time and generated PCM, not a real WebRTC/device benchmark. */
class SyntheticRecordingFlowTest{
    @get:Rule val folder=TemporaryFolder()
    private fun store()=PendingRecordings(folder.newFolder().toPath(),
        KeyGenerator.getInstance("AES").apply{init(256)}.generateKey())
    @Test fun minuteOfDualLanePcmWithPeriodicRenewal(){
        var now=0L;val l=CaptureLease{now};assertTrue(l.grant(0))
        val store=store()
        val id=RecordingPump(store.prepare({},l::allowed,{now}),l).use{p->
            val local=ByteBuffer.wrap(ByteArray(320){1})
            val remote=ByteBuffer.wrap(ByteArray(320){2})
            repeat(6000){i->
                now=i*10L
                if(i>0 && i%200==0)assertTrue(l.grant(now))
                assertEquals(PcmOffer.ACCEPTED,p.offer(PcmDirection.LOCAL,now*1_000_000L,16000,1,160,local))
                assertEquals(PcmOffer.ACCEPTED,p.offer(PcmDirection.REMOTE,now*1_000_000L,16000,1,160,remote))
                if(i%4==3)p.pump()
            }
            assertEquals(6000L to 6000L,p.laneCounts())
            assertEquals(0L,p.droppedFrames());p.finish()
        }
        val info=store.source(id,PcmDirection.LOCAL){}.first
        assertEquals(60_000L,info.durationMs)
        assertEquals(6000L,info.localFrames);assertEquals(6000L,info.remoteFrames)
        assertEquals(0L,info.droppedFrames)
    }
    @Test fun stalledConsumerCountsQueueOverflows(){
        val l=CaptureLease{0L};l.grant(0)
        val store=store()
        val id=RecordingPump(store.prepare({},l::allowed,{0L}),l).use{p->
            val pcm=ByteBuffer.wrap(ByteArray(320){1})
            repeat(40){i->
                val expected=if(i<32)PcmOffer.ACCEPTED else PcmOffer.FULL
                assertEquals(expected,p.offer(PcmDirection.LOCAL,i*10_000_000L,16000,1,160,pcm))
            }
            p.pump();p.pump()
            assertEquals(32L to 0L,p.laneCounts())
            assertEquals(8L,p.droppedFrames());p.finish()
        }
        assertEquals(8L,store.source(id,PcmDirection.LOCAL){}.first.droppedFrames)
    }
}
