// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Bounded centered FIR before the existing rational streaming resampler.
 * Constant edge extension preserves sample origin and count without retaining the recording.
 * Equal-rate/upsampling intentionally bypass the FIR. Not a calibrated noise reducer. */
class SpeechPcmResampler(private val sourceRate:Int,private val targetRate:Int=16_000){
    private val converter=PcmResampler(sourceRate,targetRate)
    private val radius=if(sourceRate>targetRate)ceil(6.0*sourceRate/targetRate).toInt() else 0
    private val kernel=DoubleArray(radius+1)
    private val ring=IntArray(radius*2+1)
    private var write=0
    private var frames=0L
    private var last=0
    private var finished=false
    init{
        if(radius>0){
            val cutoff=0.42*targetRate/sourceRate
            var sum=0.0
            for(i in 0..radius){
                val ideal=if(i==0)2*cutoff else sin(2*PI*cutoff*i)/(PI*i)
                val window=0.54+0.46*cos(PI*i/radius)
                kernel[i]=ideal*window
                sum+=kernel[i]*(if(i==0)1 else 2)
            }
            for(i in kernel.indices)kernel[i]/=sum
        }
    }
    fun accept(sample:Int,emit:(Short)->Unit){
        check(!finished)
        require(sample in Short.MIN_VALUE..Short.MAX_VALUE)
        if(radius==0){
            converter.accept(sample,emit)
            frames++
            return
        }
        if(frames==0L)ring.fill(sample)
        last=sample
        push(sample,emit)
    }
    private fun push(sample:Int,emit:(Short)->Unit){
        ring[write]=sample
        write++
        if(write==ring.size)write=0
        frames++
        if(frames<=radius)return
        val center=(write+radius)%ring.size
        var value=ring[center]*kernel[0]
        var left=center
        var right=center
        for(i in 1..radius){
            if(--left<0)left=ring.lastIndex
            if(++right==ring.size)right=0
            value+=(ring[left]+ring[right])*kernel[i]
        }
        converter.accept(value.roundToInt().coerceIn(Short.MIN_VALUE.toInt(),Short.MAX_VALUE.toInt()),emit)
    }
    /** Must be called exactly once at successful end of stream. No extra samples for empty input. */
    fun finish(emit:(Short)->Unit){
        check(!finished)
        finished=true
        try{
            if(frames>0&&radius>0)repeat(radius){push(last,emit)}
        }finally{clear()}
    }
    /** Abort or release scratch data; cannot be reused. */
    fun clear(){
        ring.fill(0)
        last=0
        finished=true
    }
}
