// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections

data class SilenceInterval(val startMs:Long,val endMs:Long){
    init{require(startMs>=0&&endMs-startMs>=SilenceScan.MIN_MS)}
}
data class SilenceSeek(val targetMs:Long,val interval:SilenceInterval){
    fun accepts(actualMs:Long)=actualMs>=targetMs-50&&actualMs<interval.endMs
}
/** Immutable bounded intervals. Never skip unobserved samples or quiet nonzero audio. */
class SilenceMap(intervals:List<SilenceInterval>){
    val intervals:List<SilenceInterval> = Collections.unmodifiableList(intervals.toList())
    init{require(this.intervals.size<=SilenceScan.MAX_INTERVALS&&this.intervals.zipWithNext().all{(a,b)->a.endMs<=b.startMs})}
    fun seekAt(ms:Long):SilenceSeek?{
        var lo=0;var hi=intervals.size
        while(lo<hi){
            val mid=lo+(hi-lo)/2
            if(intervals[mid].endMs<=ms)lo=mid+1 else hi=mid
        }
        val interval=intervals.getOrNull(lo)?:return null
        val target=interval.endMs-250
        if(ms<interval.startMs+250||target-ms<500)return null
        return SilenceSeek(target,interval)
    }
}

/** Streaming exact digital zero detection. Timestamp discontinuities split runs;
 * overlap fails closed. No waveform inference, threshold or plaintext staging. */
class SilenceScan(private val durationMs:Long,private val guard:()->Unit={}){
    companion object{
        const val MIN_MS=1500L
        const val MAX_INTERVALS=4096
        fun wav(source:SeekableAudio,durationMs:Long,guard:()->Unit={}):SilenceMap{
            val f=PcmWaveform.layout(source,DecodedWaveformAccumulator.MAX_PCM_BYTES,guard)
            val actual=f.dataSize/f.align*1000/f.rate
            require(kotlin.math.abs(actual-durationMs)<=1L)
            val scan=SilenceScan(durationMs,guard)
            val scratch=ByteArray(32*1024)
            try{
                var offset=0L
                while(offset<f.dataSize){
                    guard()
                    val n=minOf(scratch.size.toLong(),f.dataSize-offset).toInt()
                    PcmWaveform.exact(source,f.dataAt+offset,scratch,n,guard)
                    scan.accept(ByteBuffer.wrap(scratch,0,n),f.rate.toInt(),f.channels,(offset/f.align)*1_000_000/f.rate)
                    offset+=n
                }
                return scan.finish()
            }finally{scratch.fill(0)}
        }
    }
    init{require(DecodedWaveformAccumulator.supportedDuration(durationMs))}
    private val rows=ArrayList<SilenceInterval>()
    private var rate=0
    private var channels=0
    private var traversed=0L
    private var nextFrame=0L
    private var runStart=-1L
    private var finished=false

    private fun closeRun(endFrame:Long){
        if(runStart<0)return
        val start=(runStart*1000+rate-1)/rate
        val end=minOf(durationMs,endFrame*1000/rate)
        runStart=-1
        if(end-start>=MIN_MS){
            require(rows.size<MAX_INTERVALS){"Too many silence intervals"}
            rows.add(SilenceInterval(start,end))
        }
    }

    fun accept(pcm:ByteBuffer,sampleRate:Int,channelCount:Int,ptsUs:Long){
        guard();check(!finished)
        require(sampleRate in 4000..192000&&channelCount in 1..8&&ptsUs in 0..(durationMs*1000+250_000))
        if(rate!=0)require(rate==sampleRate&&channels==channelCount){"PCM format changed"}
        rate=sampleRate;channels=channelCount
        val size=pcm.remaining()
        val frameBytes=channels*2
        require(size>0&&size%frameBytes==0&&size.toLong()<=DecodedWaveformAccumulator.MAX_PCM_BYTES-traversed)
        val start=(ptsUs*rate+500_000)/1_000_000
        val end=start+size/frameBytes
        require(start>=nextFrame&&end<=(durationMs*1000+250_000)*rate/1_000_000){"Invalid PCM timeline"}
        if(start!=nextFrame)closeRun(nextFrame)
        traversed+=size
        pcm.order(ByteOrder.LITTLE_ENDIAN)
        var frame=start
        while(pcm.hasRemaining()){
            if(frame%1024==0L)guard()
            var zero=true
            repeat(channels){if(pcm.short.toInt()!=0)zero=false}
            if(zero){if(runStart<0)runStart=frame}else closeRun(frame)
            frame++
        }
        nextFrame=end
        guard()
    }

    fun finish():SilenceMap{
        guard();check(!finished);require(traversed>0)
        closeRun(nextFrame)
        finished=true
        return SilenceMap(rows).also{guard()}
    }
}
