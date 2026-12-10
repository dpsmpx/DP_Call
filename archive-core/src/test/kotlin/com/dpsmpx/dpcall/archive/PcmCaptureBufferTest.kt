// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class PcmCaptureBufferTest {
    private fun frame(value:Int)=ByteBuffer.wrap(ByteArray(320){value.toByte()})
    private fun offer(b:PcmCaptureBuffer,s:PcmCaptureBuffer.Session,d:PcmDirection=PcmDirection.LOCAL,t:Long=0,v:Int=1)=
        b.offer(s,d,t,16_000,1,160,frame(v))
    @Test fun copiesNativeMemoryAndPreservesPosition(){
        val b=PcmCaptureBuffer();val s=b.open()
        val src=ByteBuffer.allocateDirect(324);src.position(4)
        for(i in 4 until 324)src.put(i,7.toByte())
        assertEquals(PcmOffer.ACCEPTED,b.offer(s,PcmDirection.LOCAL,2,16_000,1,160,src))
        assertEquals(4,src.position())
        src.put(4,99.toByte())
        val out=ByteArray(320)
        val meta=b.poll(s,PcmDirection.LOCAL,out)!!
        assertEquals(2L,meta.timestampNanos);assertEquals(320,meta.bytes)
        assertTrue(out.all{it==7.toByte()})
    }
    @Test fun directionsAndOverflowAreIndependent(){
        val b=PcmCaptureBuffer(1);val s=b.open()
        assertEquals(PcmOffer.ACCEPTED,offer(b,s))
        assertEquals(PcmOffer.FULL,offer(b,s,t=1))
        assertEquals(PcmOffer.ACCEPTED,offer(b,s,PcmDirection.REMOTE,v=9))
        val out=ByteArray(320)
        assertNotNull(b.poll(s,PcmDirection.REMOTE,out));assertEquals(9.toByte(),out[0])
        assertNotNull(b.poll(s,PcmDirection.LOCAL,out));assertEquals(1.toByte(),out[0])
        assertEquals(1L,s.droppedFrames())
    }
    @Test fun closeDiscardsAndRejectsLateCallbacks(){
        val b=PcmCaptureBuffer();val s=b.open();offer(b,s);b.close(s)
        assertNull(b.poll(s,PcmDirection.LOCAL,ByteArray(320)))
        assertEquals(PcmOffer.INACTIVE,offer(b,s))
        val fresh=b.open()
        b.close(s)
        assertEquals(PcmOffer.INACTIVE,offer(b,s))
        assertEquals(PcmOffer.ACCEPTED,offer(b,fresh))
        assertEquals(0L,fresh.droppedFrames())
    }
    @Test fun invalidFormatAndLengthRejected(){
        val b=PcmCaptureBuffer();val s=b.open()
        for(rate in listOf(0,Int.MAX_VALUE,96_000))
            assertEquals(PcmOffer.INVALID,b.offer(s,PcmDirection.LOCAL,0,rate,1,160,frame(1)))
        assertEquals(PcmOffer.INVALID,b.offer(s,PcmDirection.LOCAL,0,16_000,0,160,frame(1)))
        assertEquals(PcmOffer.INVALID,b.offer(s,PcmDirection.LOCAL,0,16_000,1,161,frame(1)))
        assertNull(b.poll(s,PcmDirection.LOCAL,ByteArray(320)))
        assertEquals(5L,s.droppedFrames())
    }
    @Test fun fifoWrapAndTimestampRollback(){
        val b=PcmCaptureBuffer(2);val s=b.open();val out=ByteArray(320)
        offer(b,s,t=10,v=1);offer(b,s,t=20,v=2)
        assertEquals(10L,b.poll(s,PcmDirection.LOCAL,out)!!.timestampNanos)
        assertEquals(PcmOffer.INVALID,offer(b,s,t=19))
        assertEquals(PcmOffer.ACCEPTED,offer(b,s,t=30,v=3))
        b.poll(s,PcmDirection.LOCAL,out);assertEquals(2.toByte(),out[0])
        b.poll(s,PcmDirection.LOCAL,out);assertEquals(3.toByte(),out[0])
        assertNull(b.poll(s,PcmDirection.LOCAL,out))
    }
    @Test fun undersizedConsumerDoesNotLoseFrame(){
        val b=PcmCaptureBuffer();val s=b.open();offer(b,s)
        assertThrows(IllegalArgumentException::class.java){b.poll(s,PcmDirection.LOCAL,ByteArray(10))}
        assertNotNull(b.poll(s,PcmDirection.LOCAL,ByteArray(320)))
    }
    @Test fun fullRateStereoAndBounds(){
        val b=PcmCaptureBuffer();val s=b.open()
        assertEquals(PcmOffer.ACCEPTED,b.offer(s,PcmDirection.REMOTE,0,48_000,2,960,ByteBuffer.allocate(3840)))
        val f=b.poll(s,PcmDirection.REMOTE,ByteArray(3840))!!
        assertEquals(2,f.channels);assertEquals(960,f.frames)
        assertThrows(IllegalArgumentException::class.java){PcmCaptureBuffer(129)}
        assertThrows(IllegalArgumentException::class.java){PcmCaptureBuffer(1,8193)}
    }
}
