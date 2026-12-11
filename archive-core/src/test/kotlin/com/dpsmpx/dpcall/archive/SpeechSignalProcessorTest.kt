// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class SpeechSignalProcessorTest{
    @Test fun baselineNeverChangesSamples(){
        val input=shortArrayOf(-32768,0,500,32767,11)
        val original=input.copyOf()
        val p=SpeechSignalProcessor()
        p.process(input,input.size)
        assertArrayEquals(original,input)
        assertFalse(p.quality().normalized)
    }
    @Test fun measuresOnlyValidSamples(){
        val p=SpeechSignalProcessor()
        p.process(shortArrayOf(0,127,-32768,32767),3)
        val q=p.quality()
        assertEquals(3L,q.samples)
        assertEquals(100.0,q.peakPercent,0.001)
        assertEquals(200.0/3,q.quietPercent,0.001)
        assertEquals(100.0/3,q.fullScalePercent,0.001)
    }
    @Test fun silenceAndVeryQuietNoiseNotAmplified(){
        val p=SpeechSignalProcessor(true)
        val input=ShortArray(100){100}
        p.process(input,input.size)
        assertTrue(input.all{it.toInt()==100})
        val silent=ShortArray(100)
        p.process(silent,silent.size)
        assertTrue(silent.all{it.toInt()==0})
    }
    @Test fun quietSpeechGainBoundedAndMetricsBeforeGain(){
        val p=SpeechSignalProcessor(true)
        val block=ShortArray(100){if(it%2==0)1000 else -1000}
        p.process(block,block.size)
        assertTrue(block[0].toInt() in 1001..4000)
        assertEquals(100000.0/32768,p.quality().peakPercent,0.001)
        assertEquals(20*kotlin.math.log10(1000.0/32768),p.quality().rmsDbfs,0.001)
    }
    @Test fun suddenLoudBlockCannotClipAfterGain(){
        val p=SpeechSignalProcessor(true)
        repeat(30){p.process(ShortArray(3200){500},3200)}
        val loud=shortArrayOf(-32768,32767,1000)
        p.process(loud,3)
        assertTrue(loud.all{it.toInt() in -30000..30000})
        assertEquals(100.0,p.quality().peakPercent,0.001)
    }
    @Test fun quietAfterAttenuationIsNotChanged(){
        val p=SpeechSignalProcessor(true)
        p.process(shortArrayOf(-32768,32767),2)
        val quiet=ShortArray(100){100}
        p.process(quiet,quiet.size)
        assertTrue(quiet.all{it.toInt()==100})
    }
    @Test fun trailingBufferNotTouched(){
        val p=SpeechSignalProcessor(true)
        val block=shortArrayOf(500,500,123)
        p.process(block,2)
        assertEquals(123,block[2].toInt())
        assertEquals(2L,p.quality().samples)
    }
    @Test fun emptyAndInvalidCounts(){
        val p=SpeechSignalProcessor(true)
        p.process(shortArrayOf(),0)
        assertEquals(0L,p.quality().samples)
        assertEquals(-120.0,p.quality().rmsDbfs,0.0)
        assertThrows(IllegalArgumentException::class.java){p.process(shortArrayOf(1),2)}
    }
    @Test fun measurementAccumulatesAcrossChunks(){
        val p=SpeechSignalProcessor()
        repeat(4){p.process(ShortArray(1000){1000},1000)}
        assertEquals(4000L,p.quality().samples)
        assertEquals(20*kotlin.math.log10(1000.0/32768),p.quality().rmsDbfs,0.001)
    }
}
