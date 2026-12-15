// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID

data class AudioExportRange(val startMs:Long,val endMs:Long){
    init{require(startMs>=0&&endMs>startMs&&endMs<=Int.MAX_VALUE.toLong())}
}
class RangeExportPlan internal constructor(val recordingId:UUID,val audioHash:String,val range:AudioExportRange,
    val format:TranscriptExportFormat,internal val digest:String,val decodedAudio:Boolean=false)

object RangeTranscriptExport{
    fun select(value:LocalTranscript,range:AudioExportRange,guard:()->Unit={}):LocalTranscript{
        val rows=ArrayList<TranscriptSegment>()
        val corrections=HashMap<Int,String>()
        for((i,row) in value.segments.withIndex()){
            guard()
            if(row.startMs>=range.startMs&&row.endMs<=range.endMs&&row.endMs>row.startMs){
                value.originalTexts[i]?.let{corrections[rows.size]=it};rows.add(row)
            }
        }
        require(rows.isNotEmpty()){"No complete utterances"}
        guard()
        return LocalTranscript(value.model,rows,null,corrections)
    }
    fun write(id:UUID,value:LocalTranscript,range:AudioExportRange,format:TranscriptExportFormat,
        output:OutputStream,guard:()->Unit={}){
        require(!format.isAudio)
        TranscriptExport.write(id,select(value,range,guard),format,output,guard)
    }
    fun digest(id:UUID,value:LocalTranscript,range:AudioExportRange,format:TranscriptExportFormat,guard:()->Unit={}):String{
        val hash=MessageDigest.getInstance("SHA-256")
        val sink=object:OutputStream(){
            override fun write(b:Int){guard();hash.update(b.toByte())}
            override fun write(b:ByteArray,off:Int,len:Int){guard();hash.update(b,off,len)}
        }
        write(id,value,range,format,sink,guard)
        guard()
        return hash.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
    }
}

/** No transcoding or plaintext scratch file. Round sample boundaries inward. */
object WaveRangeExport{
    const val MAX_BYTES=64L*1024*1024
    class Cut internal constructor(internal val at:Long,internal val bytes:Long,
        internal val rate:Int,internal val channels:Int,internal val sourceSize:Long)
    fun plan(source:SeekableAudio,range:AudioExportRange,guard:()->Unit={}):Cut{
        val f=PcmWaveform.layout(source,0xffffffffL,guard)
        val start=(range.startMs*f.rate+999)/1000
        val end=range.endMs*f.rate/1000
        require(end>start&&end<=f.dataSize/f.align)
        val bytes=(end-start)*f.align
        require(bytes in 1..MAX_BYTES)
        guard()
        return Cut(f.dataAt+start*f.align,bytes,f.rate.toInt(),f.channels,source.size)
    }
    internal fun pcm16Header(rate:Int,channels:Int,bytes:Long):ByteArray{
        require(rate in 4000..192000&&channels in 1..2&&bytes in 1..MAX_BYTES&&bytes%(channels*2)==0L)
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply{
            put("RIFF".toByteArray(Charsets.US_ASCII));putInt((36+bytes).toInt())
            put("WAVEfmt ".toByteArray(Charsets.US_ASCII));putInt(16);putShort(1)
            putShort(channels.toShort());putInt(rate);putInt(rate*channels*2)
            putShort((channels*2).toShort());putShort(16)
            put("data".toByteArray(Charsets.US_ASCII));putInt(bytes.toInt())
        }.array()
    }

    fun write(source:SeekableAudio,cut:Cut,output:OutputStream,guard:()->Unit={}){
        guard();require(source.size==cut.sourceSize&&cut.at>=0&&cut.bytes in 1..MAX_BYTES&&cut.at<=source.size-cut.bytes)
        val header=pcm16Header(cut.rate,cut.channels,cut.bytes)
        val buffer=ByteArray(32*1024)
        try{
            guard();output.write(header)
            var copied=0L
            while(copied<cut.bytes){
                guard();val n=minOf(buffer.size.toLong(),cut.bytes-copied).toInt()
                PcmWaveform.exact(source,cut.at+copied,buffer,n,guard)
                guard();output.write(buffer,0,n);copied+=n
            }
            guard();output.flush();guard()
        }finally{header.fill(0);buffer.fill(0)}
    }
}
