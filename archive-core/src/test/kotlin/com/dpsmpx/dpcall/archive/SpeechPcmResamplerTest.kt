// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Test

class SpeechPcmResamplerTest{
    private fun convert(rate:Int,input:List<Int>,target:Int=16000):List<Short>{
        val r=SpeechPcmResampler(rate,target)
        val out=mutableListOf<Short>()
        input.forEach{r.accept(it){s->out.add(s)}}
        r.finish{out.add(it)}
        return out
    }
    private fun rms(samples:List<Short>):Double=
        sqrt(samples.map{it.toDouble()*it}.average())
    private fun tone(rate:Int,hz:Int):List<Int> =
        List(rate/10){(10000*sin(2*PI*hz*it/rate)).roundToInt()}
    @Test fun dcPreservedAtEdgesAndThroughout(){
        for(rate in listOf(22050,44100,48000,96000,192000)){
            val out=convert(rate,List(1000){-12345})
            assertTrue(out.isNotEmpty())
            assertTrue(out.all{it.toInt()==-12345})
        }
    }
    @Test fun countMatchesBaselineIncludingShortAndEmptyInputs(){
        for(rate in listOf(8000,16000,22050,44100,48000,192000)){
            for(n in listOf(0,1,2,7,33,1024)){
                val expected=if(n==0)0 else ((n-1L)*16000/rate+1).toInt()
                assertEquals("rate=$rate n=$n",expected,convert(rate,List(n){1000}).size)
            }
        }
    }
    @Test fun speechPassbandPreserved(){
        val output=convert(48000,tone(48000,1000)).drop(30).dropLast(30)
        assertTrue(rms(output)>6500.0)
    }
    @Test fun outOfBandToneAttenuatedAgainstUnfilteredBaseline(){
        val input=tone(48000,12000)
        val baseline=mutableListOf<Short>()
        val r=PcmResampler(48000)
        input.forEach{r.accept(it){s->baseline.add(s)}}
        val filtered=convert(48000,input)
        assertTrue(rms(filtered.drop(30).dropLast(30))<rms(baseline)*0.1)
    }
    @Test fun bypassMatchesExistingLinearPath(){
        assertEquals(listOf<Short>(0,500,1000,1500,2000),convert(8000,listOf(0,1000,2000)))
        assertEquals(listOf<Short>(-32768,0,32767),convert(16000,listOf(-32768,0,32767)))
    }
    @Test fun boundsAndLifecycle(){
        val r=SpeechPcmResampler(48000)
        assertThrows(IllegalArgumentException::class.java){r.accept(32768){}}
        r.accept(100){}
        r.clear()
        assertThrows(IllegalStateException::class.java){r.finish{}}
        assertThrows(IllegalStateException::class.java){r.accept(0){}}
    }
    @Test fun completionCannotEmitTwice(){
        val r=SpeechPcmResampler(48000)
        val out=mutableListOf<Short>()
        r.accept(100){out.add(it)}
        r.finish{out.add(it)}
        assertEquals(listOf<Short>(100),out)
        assertThrows(IllegalStateException::class.java){r.finish{out.add(it)}}
    }
}
