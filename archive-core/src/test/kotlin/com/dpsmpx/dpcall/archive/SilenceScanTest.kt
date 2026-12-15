// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException

class SilenceScanTest{
    private fun pcm(frames:Int,channels:Int=1,sample:(Int,Int)->Int={_,_->0})=
        ByteBuffer.allocate(frames*channels*2).order(ByteOrder.LITTLE_ENDIAN).apply{
            repeat(frames){i->repeat(channels){ch->putShort(sample(i,ch).toShort())}}
            flip()
        }
    @Test fun exactZeroRun(){
        val scan=SilenceScan(3000);scan.accept(pcm(24000){i,_->if(i in 8000 until 24000)0 else 1},8000,1,0)
        assertEquals(listOf(SilenceInterval(1000,3000)),scan.finish().intervals)
    }
    @Test fun quietNonzeroIsNotSilence(){
        val scan=SilenceScan(2000);scan.accept(pcm(16000){_,_->1},8000,1,0)
        assertTrue(scan.finish().intervals.isEmpty())
    }
    @Test fun channelsMustAllBeZero(){
        val scan=SilenceScan(2000);scan.accept(pcm(16000,2){_,ch->if(ch==1)-1 else 0},8000,2,0)
        assertTrue(scan.finish().intervals.isEmpty())
    }
    @Test fun adjacentBuffersJoin(){
        val scan=SilenceScan(2000);scan.accept(pcm(8000),8000,1,0);scan.accept(pcm(8000),8000,1,1_000_000)
        assertEquals(listOf(SilenceInterval(0,2000)),scan.finish().intervals)
    }
    @Test fun gapDoesNotBecomeSilence(){
        val scan=SilenceScan(3000);scan.accept(pcm(8000),8000,1,0);scan.accept(pcm(8000),8000,1,2_000_000)
        assertTrue(scan.finish().intervals.isEmpty())
    }
    @Test fun leadingMissingSamplesNotMarked(){
        val scan=SilenceScan(3000);scan.accept(pcm(16000),8000,1,1_000_000)
        assertEquals(listOf(SilenceInterval(1000,3000)),scan.finish().intervals)
    }
    @Test fun overlapFailsClosed(){
        val scan=SilenceScan(2000);scan.accept(pcm(8000),8000,1,0)
        assertThrows(IllegalArgumentException::class.java){scan.accept(pcm(8000),8000,1,999_000)}
    }
    @Test fun shortRunsNotIncluded(){
        val scan=SilenceScan(2000);scan.accept(pcm(16000){i,_->if(i==8000)1 else 0},8000,1,0)
        assertTrue(scan.finish().intervals.isEmpty())
    }
    @Test fun paddingNotIncluded(){
        val scan=SilenceScan(2000);scan.accept(pcm(17600),8000,1,0)
        assertEquals(listOf(SilenceInterval(0,2000)),scan.finish().intervals)
    }
    @Test fun invalidFormatAndBounds(){
        val scan=SilenceScan(2000);scan.accept(pcm(8000),8000,1,0)
        assertThrows(IllegalArgumentException::class.java){scan.accept(pcm(8000),16000,1,1_000_000)}
        assertThrows(IllegalArgumentException::class.java){SilenceScan(7200001)}
        assertThrows(IllegalArgumentException::class.java){SilenceScan(2000).accept(ByteBuffer.allocate(3),8000,1,0)}
    }
    @Test fun seekMargins(){
        val map=SilenceMap(listOf(SilenceInterval(1000,3000)))
        assertNull(map.seekAt(1249));assertEquals(2750L,map.seekAt(1250)!!.targetMs)
        assertNull(map.seekAt(2251));assertNull(map.seekAt(3000))
    }
    @Test fun seekLandingBounded(){
        val seek=SilenceMap(listOf(SilenceInterval(0,2000))).seekAt(250)!!
        assertTrue(seek.accepts(1700));assertFalse(seek.accepts(1699));assertFalse(seek.accepts(2000))
    }
    @Test fun multipleIntervalsAndEmpty(){
        val map=SilenceMap(listOf(SilenceInterval(0,2000),SilenceInterval(4000,6000)))
        assertNull(map.seekAt(3000));assertEquals(5750L,map.seekAt(4300)!!.targetMs)
        assertNull(SilenceMap(emptyList()).seekAt(0))
    }
    @Test fun cancellation(){
        var n=0
        val scan=SilenceScan(2000){if(++n==3)throw CancellationException()}
        assertThrows(CancellationException::class.java){scan.accept(pcm(16000),8000,1,0)}
    }
}
