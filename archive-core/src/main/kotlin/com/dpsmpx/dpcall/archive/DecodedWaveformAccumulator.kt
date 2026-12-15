// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import kotlin.math.abs

/** Peak envelope from actual decoder frames on the player timeline. No downmix,
 * resampling or invented peaks. Bins without frames remain explicitly unobserved. */
class DecodedWaveformAccumulator(val durationMs:Long,private val guard:()->Unit={}){
    companion object{
        const val MAX_DURATION_MS=2L*60*60*1000
        const val MAX_PCM_BYTES=512L*1024*1024
        const val MAX_PADDING_US=250_000L
        fun supportedDuration(ms:Long)=ms in 1..MAX_DURATION_MS
    }
    init{require(supportedDuration(durationMs))}
    private val durationUs=durationMs*1000L
    private val bins=minOf(PcmWaveform.MAX_BINS.toLong(),durationMs).toInt()
    private val peaks=IntArray(bins)
    private val observed=BooleanArray(bins)
    private var bytes=0L
    private var rate=0
    private var channels=0
    private var previousPts=-1L
    private var finished=false

    fun accept(pcm:ByteBuffer,sampleRate:Int,channelCount:Int,ptsUs:Long){
        guard();check(!finished)
        require(sampleRate in 4000..192000&&channelCount in 1..8&&ptsUs>=0&&ptsUs>=previousPts)
        if(rate!=0)require(rate==sampleRate&&channels==channelCount){"PCM format changed"}
        val size=pcm.remaining()
        val frameBytes=channelCount*2
        require(size>0&&size%frameBytes==0&&size.toLong()<=MAX_PCM_BYTES-bytes)
        val frames=size/frameBytes
        require(ptsUs<=durationUs+MAX_PADDING_US&&frames.toLong()*1_000_000L/sampleRate<=durationUs+MAX_PADDING_US-ptsUs){"Invalid PCM timeline"}
        rate=sampleRate;channels=channelCount;previousPts=ptsUs;bytes+=size
        pcm.order(ByteOrder.LITTLE_ENDIAN)
        // Advance the integer timestamp without one division per frame.
        var time=ptsUs
        var remainder=0
        val step=1_000_000/sampleRate
        val extra=1_000_000%sampleRate
        var bin=if(time<durationUs)(time*bins/durationUs).toInt() else bins
        var nextBoundary=if(bin<bins)((bin+1L)*durationUs+bins-1)/bins else durationUs
        for(i in 0 until frames){
            if(i%1024==0)guard()
            var peak=0
            repeat(channelCount){peak=maxOf(peak,abs(pcm.short.toInt()))}
            if(time<durationUs){
                while(bin<bins-1&&time>=nextBoundary){
                    bin++;nextBoundary=((bin+1L)*durationUs+bins-1)/bins
                }
                peaks[bin]=maxOf(peaks[bin],peak);observed[bin]=true
            }
            time+=step;remainder+=extra
            if(remainder>=sampleRate){time++;remainder-=sampleRate}
        }
        guard()
    }

    fun finish():AudioWaveform{
        guard();check(!finished);require(bytes>0&&observed.any{it})
        finished=true
        return AudioWaveform(durationMs,Collections.unmodifiableList(peaks.toList()),
            Collections.unmodifiableList(observed.toList())).also{guard()}
    }
}
