// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.IOException
import java.util.Collections
import kotlin.math.abs

data class AudioWaveform(val durationMs:Long,val peaks:List<Int>,
    val observed:List<Boolean> = List(peaks.size){true}){
    init{require(durationMs>0&&peaks.size in 1..PcmWaveform.MAX_BINS&&peaks.all{it in 0..32768}&&
        observed.size==peaks.size&&observed.any{it}&&peaks.indices.all{observed[it]||peaks[it]==0})}
}

/** Exact per-bin peaks over all PCM16 samples; no codec guessing, sampling or plaintext file. */
object PcmWaveform{
    const val MAX_BINS=256
    const val MAX_DATA_BYTES=64L*1024*1024
    private const val MAX_CHUNKS=1024
    private fun u16(b:ByteArray,i:Int)=(b[i].toInt() and 255) or ((b[i+1].toInt() and 255) shl 8)
    private fun u32(b:ByteArray,i:Int)=u16(b,i).toLong() or (u16(b,i+2).toLong() shl 16)
    private fun tag(b:ByteArray,i:Int,s:String)=s.indices.all{b[i+it].toInt()==s[it].code}
    internal fun exact(source:SeekableAudio,at:Long,b:ByteArray,n:Int,guard:()->Unit){
        if(at<0||n<0||n>b.size||at>source.size-n)throw IOException("Truncated WAV")
        var read=0
        while(read<n){
            guard()
            val count=source.readAt(at+read,b,read,n-read)
            if(count<=0||count>n-read)throw IOException("Truncated WAV")
            read+=count
        }
    }
    internal data class Layout(val rate:Long,val channels:Int,val align:Int,val dataAt:Long,val dataSize:Long)
    internal fun layout(source:SeekableAudio,maxDataBytes:Long,guard:()->Unit):Layout{
        val header=ByteArray(16)
        try{
            exact(source,0,header,12,guard)
            require(tag(header,0,"RIFF")&&tag(header,8,"WAVE"))
            val end=u32(header,4)+8
            require(end==source.size&&end>=12)
            var cursor=12L;var rate=0L;var channels=0;var align=0;var dataAt=-1L;var dataSize=0L;var chunks=0
            while(cursor<end){
                guard();require(++chunks<=MAX_CHUNKS&&end-cursor>=8)
                exact(source,cursor,header,8,guard)
                val size=u32(header,4);val start=cursor+8;val next=start+size+(size and 1L)
                require(next<=end)
                when{
                    tag(header,0,"fmt ")->{
                        require(rate==0L&&size>=16)
                        exact(source,start,header,16,guard)
                        require(u16(header,0)==1&&u16(header,14)==16)
                        channels=u16(header,2);rate=u32(header,4);align=u16(header,12)
                        require(channels in 1..2&&rate in 8000..192000&&align==channels*2&&u32(header,8)==rate*align)
                    }
                    tag(header,0,"data")->{
                        require(dataAt<0&&size in 1..maxDataBytes)
                        dataAt=start;dataSize=size
                    }
                }
                cursor=next
            }
            require(rate>0&&dataAt>=0&&dataSize%align==0L)
            return Layout(rate,channels,align,dataAt,dataSize)
        }finally{header.fill(0)}
    }
    fun read(source:SeekableAudio,guard:()->Unit={}):AudioWaveform{
        val buffer=ByteArray(32*1024)
        try{
            val layout=layout(source,MAX_DATA_BYTES,guard)
            val rate=layout.rate;val channels=layout.channels;val align=layout.align
            val dataAt=layout.dataAt;val dataSize=layout.dataSize
            val frames=dataSize/align;val duration=frames*1000/rate
            require(duration>0)
            val bins=minOf(MAX_BINS.toLong(),frames).toInt()
            val peaks=IntArray(bins)
            var offset=0L;var frame=0L
            while(offset<dataSize){
                guard()
                val n=minOf(buffer.size.toLong(),dataSize-offset).toInt()
                exact(source,dataAt+offset,buffer,n,guard)
                var i=0
                while(i<n){
                    if(i%4096==0)guard()
                    val bin=(frame*bins/frames).toInt()
                    var peak=0
                    repeat(channels){peak=maxOf(peak,abs(u16(buffer,i).toShort().toInt()));i+=2}
                    peaks[bin]=maxOf(peaks[bin],peak);frame++
                }
                offset+=n
            }
            guard()
            return AudioWaveform(duration,Collections.unmodifiableList(peaks.toList()))
        }finally{buffer.fill(0)}
    }
}
