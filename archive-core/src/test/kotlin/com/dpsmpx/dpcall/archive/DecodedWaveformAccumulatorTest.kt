// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException

class DecodedWaveformAccumulatorTest{
    private fun pcm(vararg samples:Int)=ByteBuffer.allocate(samples.size*2).order(ByteOrder.LITTLE_ENDIAN).apply{
        samples.forEach{putShort(it.toShort())};flip()
    }
    private fun block(n:Int,value:Int)=pcm(*IntArray(n){value})
    @Test fun fullTimeline(){
        val a=DecodedWaveformAccumulator(100)
        a.accept(block(800,1000),8000,1,0)
        val wave=a.finish()
        assertEquals(100L,wave.durationMs);assertEquals(100,wave.peaks.size)
        assertTrue(wave.peaks.all{it==1000});assertTrue(wave.observed.all{it})
    }
    @Test fun stereoDoesNotCancel(){
        val a=DecodedWaveformAccumulator(100)
        a.accept(pcm(*IntArray(1600){if(it%2==0)2000 else -2000}),8000,2,0)
        assertTrue(a.finish().peaks.all{it==2000})
    }
    @Test fun minShortPeak(){
        val a=DecodedWaveformAccumulator(1);a.accept(block(8,-32768),8000,1,0)
        assertEquals(listOf(32768),a.finish().peaks)
    }
    @Test fun silenceVersusGap(){
        val a=DecodedWaveformAccumulator(100);a.accept(block(80,0),8000,1,20_000)
        val wave=a.finish()
        assertTrue(wave.peaks.all{it==0});assertEquals(10,wave.observed.count{it})
        assertFalse(wave.observed.first());assertTrue(wave.observed[20])
    }
    @Test fun timestampsPlaceSecondBuffer(){
        val a=DecodedWaveformAccumulator(100)
        a.accept(block(80,100),8000,1,0);a.accept(block(80,500),8000,1,90_000)
        val wave=a.finish()
        assertEquals(100,wave.peaks.first());assertEquals(500,wave.peaks.last());assertFalse(wave.observed[50])
    }
    @Test fun bounds(){
        assertFalse(DecodedWaveformAccumulator.supportedDuration(0))
        assertFalse(DecodedWaveformAccumulator.supportedDuration(DecodedWaveformAccumulator.MAX_DURATION_MS+1))
        assertThrows(IllegalArgumentException::class.java){DecodedWaveformAccumulator(-1)}
        assertEquals(536870912L,DecodedWaveformAccumulator.MAX_PCM_BYTES)
    }
    @Test fun maxBins(){
        val a=DecodedWaveformAccumulator(1000);a.accept(block(8000,10),8000,1,0)
        assertEquals(256,a.finish().peaks.size)
    }
    @Test fun unorderedTimestampRejected(){
        val a=DecodedWaveformAccumulator(100);a.accept(block(8,1),8000,1,20_000)
        assertThrows(IllegalArgumentException::class.java){a.accept(block(8,1),8000,1,10_000)}
    }
    @Test fun invalidTimelineRejected(){
        val a=DecodedWaveformAccumulator(100)
        assertThrows(IllegalArgumentException::class.java){a.accept(block(8,1),8000,1,-1)}
        assertThrows(IllegalArgumentException::class.java){a.accept(block(8,1),8000,1,400_000)}
    }
    @Test fun paddingNotPainted(){
        val a=DecodedWaveformAccumulator(1);a.accept(pcm(*IntArray(16){if(it<8)100 else 2000}),8000,1,0)
        assertEquals(listOf(100),a.finish().peaks)
    }
    @Test fun formatChangeRejected(){
        val a=DecodedWaveformAccumulator(100);a.accept(block(8,1),8000,1,0)
        assertThrows(IllegalArgumentException::class.java){a.accept(block(8,1),16000,1,1000)}
    }
    @Test fun incompleteFrameRejected(){
        val a=DecodedWaveformAccumulator(100)
        assertThrows(IllegalArgumentException::class.java){a.accept(ByteBuffer.allocate(3),8000,1,0)}
    }
    @Test fun emptyOrOnlyPaddingRejected(){
        assertThrows(IllegalArgumentException::class.java){DecodedWaveformAccumulator(100).finish()}
        val a=DecodedWaveformAccumulator(100);a.accept(block(8,1),8000,1,100_000)
        assertThrows(IllegalArgumentException::class.java){a.finish()}
    }
    @Test fun cancellationDuringFrames(){
        var checks=0
        val a=DecodedWaveformAccumulator(1000){if(++checks==3)throw CancellationException()}
        assertThrows(CancellationException::class.java){a.accept(block(8000,1),8000,1,0)}
    }
    @Test fun rationalClockAndSingleFinish(){
        val a=DecodedWaveformAccumulator(100)
        a.accept(block(4410,42),44100,1,0)
        assertTrue(a.finish().observed.all{it})
        assertThrows(IllegalStateException::class.java){a.finish()}
    }
}
