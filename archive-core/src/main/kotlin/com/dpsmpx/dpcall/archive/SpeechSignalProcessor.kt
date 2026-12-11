// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class PcmSignalQuality(val samples:Long,val rmsDbfs:Double,val peakPercent:Double,
    val quietPercent:Double,val fullScalePercent:Double,val normalized:Boolean)

/** Per-recording mono PCM16 measurements and optional bounded block gain.
 * Statistics describe the ASR input before gain, not the original channel signal.
 * No waveform retention, sample removal or claim of noise suppression. */
class SpeechSignalProcessor(private val normalize:Boolean=false){
    private var samples=0L
    private var energy=0.0
    private var peak=0
    private var quiet=0L
    private var nearFull=0L
    private var gain=1.0

    fun process(pcm:ShortArray,count:Int){
        require(count in 0..pcm.size)
        if(count==0)return
        var blockEnergy=0L
        var blockPeak=0
        for(i in 0 until count){
            val v=pcm[i].toInt()
            val magnitude=abs(v)
            blockEnergy+=v.toLong()*v
            if(magnitude>blockPeak)blockPeak=magnitude
            if(magnitude<128)quiet++
            if(magnitude>=32760)nearFull++
        }
        samples+=count.toLong()
        energy+=blockEnergy.toDouble()
        peak=maxOf(peak,blockPeak)
        if(!normalize)return
        val rms=sqrt(blockEnergy.toDouble()/count)
        if(rms<256.0 && blockPeak<=30000){gain=1.0;return}
        val wanted=if(rms<256.0)1.0 else (4000.0/rms).coerceIn(1.0,4.0)
        val safe=if(blockPeak==0)1.0 else minOf(4.0,30000.0/blockPeak)
        val target=minOf(wanted,safe)
        gain=if(target<gain)target else gain+(target-gain)*0.25
        gain=minOf(gain,safe)
        if(gain==1.0)return
        for(i in 0 until count)pcm[i]=(pcm[i]*gain).roundToInt().coerceIn(-30000,30000).toShort()
    }
    fun quality():PcmSignalQuality{
        val denominator=samples.coerceAtLeast(1).toDouble()
        val rms=sqrt(energy/denominator)/32768.0
        return PcmSignalQuality(samples,if(rms>0)20*log10(rms) else -120.0,
            100.0*peak/32768.0,100.0*quiet/denominator,100.0*nearFull/denominator,normalize)
    }
}
