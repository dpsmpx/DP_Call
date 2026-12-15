// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

/** PCM16 native frames on the decoder's reported timebase. No inserted silence
 * or fabricated samples; discontinuous selections fail closed. */
class DecodedRangePcm(private val range:AudioExportRange,private val output:OutputStream?=null,
    private val guard:()->Unit={}):AutoCloseable{
    data class Result(val rate:Int,val channels:Int,val bytes:Long,val digest:String){
        fun wavHeader():ByteArray=WaveRangeExport.pcm16Header(rate,channels,bytes)
    }
    private var rate=0
    private var channels=0
    private var first=0L
    private var last=0L
    private var next=0L
    private var previousPts=-1L
    private var traversed=0L
    private var written=0L
    private var closed=false
    private val hash=MessageDigest.getInstance("SHA-256")
    private val buffer=ByteArray(32*1024)
    val complete:Boolean get()=rate!=0&&next==last
    init{require(range.endMs<=DecodedWaveformAccumulator.MAX_DURATION_MS)}

    fun accept(pcm:ByteBuffer,sampleRate:Int,channelCount:Int,ptsUs:Long){
        guard();check(!closed&&!complete)
        require(sampleRate in 4000..192000&&channelCount in 1..2)
        require(ptsUs in 0..(DecodedWaveformAccumulator.MAX_DURATION_MS*1000L+250_000)&&ptsUs>=previousPts)
        previousPts=ptsUs
        if(rate==0){
            rate=sampleRate;channels=channelCount
            first=(range.startMs*rate+999)/1000
            last=range.endMs*rate/1000
            require(last>first&&(last-first)*channels*2 in 1..WaveRangeExport.MAX_BYTES)
            next=first
        }else require(rate==sampleRate&&channels==channelCount){"PCM format changed"}
        val frameBytes=channels*2
        val size=pcm.remaining()
        require(size>0&&size%frameBytes==0&&size.toLong()<=DecodedWaveformAccumulator.MAX_PCM_BYTES-traversed)
        traversed+=size
        // MediaCodec timestamps are microseconds; nearest frame avoids ordinary
        // sub-frame timestamp quantization. Selection itself rounds inward.
        val blockStart=(ptsUs*rate+500_000)/1_000_000
        val blockEnd=blockStart+size/frameBytes
        val a=maxOf(first,blockStart);val b=minOf(last,blockEnd)
        if(b<=a){
            require(blockStart<last){"Missing selected samples"}
            return
        }
        require(a==next){"Gap or overlap in selected PCM"}
        pcm.position(pcm.position()+((a-blockStart)*frameBytes).toInt())
        var remaining=(b-a)*frameBytes
        while(remaining>0){
            guard()
            val n=minOf(buffer.size.toLong(),remaining).toInt()
            pcm.get(buffer,0,n);hash.update(buffer,0,n)
            guard();output?.write(buffer,0,n)
            remaining-=n;written+=n
        }
        next=b
        guard()
    }

    fun finish():Result{
        guard();check(!closed);require(complete&&written==(last-first)*channels*2)
        val result=Result(rate,channels,written,hash.digest().joinToString(""){"%02x".format(it.toInt() and 255)})
        close();guard()
        return result
    }
    override fun close(){closed=true;buffer.fill(0)}
}
