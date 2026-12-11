// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.crypto.SecretKey

data class PcmJournalInfo(val localFrames:Long,val remoteFrames:Long,val droppedFrames:Long,
                          val durationMs:Long)

internal class PcmJournalReader(input:InputStream,private val guard:()->Unit):AutoCloseable {
    private val data=DataInputStream(input)
    private val counts=LongArray(2)
    private val last=arrayOfNulls<Long>(2)
    private var done=false
    private var dropped=0L
    init {
        try {
            guard()
            if(data.readInt()!=EncryptedPcmJournal.FORMAT || data.readInt()!=1)throw IOException("Unsupported PCM journal")
        }catch(e:Exception){close();throw e}
    }
    fun next(scratch:ByteArray):PcmFrame?{
        guard()
        if(done)return null
        val lane=data.readUnsignedByte()
        if(lane==EncryptedPcmJournal.END){
            if(data.readLong()!=counts[0] || data.readLong()!=counts[1])throw IOException("Invalid PCM footer counts")
            dropped=data.readLong()
            if(dropped<0 || counts.all{it==0L} || data.read()!=-1)throw IOException("Invalid PCM footer")
            done=true;guard();return null
        }
        if(lane !in 0..1)throw IOException("Invalid PCM direction")
        val ts=data.readLong();val rate=data.readInt();val channels=data.readInt()
        val frames=data.readInt();val length=data.readInt()
        if(rate !in 8000..48000 || channels !in 1..2 || frames !in 1..rate/50 ||
            length!=frames*channels*2 || length>scratch.size ||
            last[lane]?.let{ts<it}==true)throw IOException("Invalid PCM frame")
        data.readFully(scratch,0,length)
        last[lane]=ts;counts[lane]++
        guard()
        return PcmFrame(PcmDirection.values()[lane],ts,rate,channels,frames,length)
    }
    fun info(durationMs:Long):PcmJournalInfo{
        check(done)
        return PcmJournalInfo(counts[0],counts[1],dropped,durationMs)
    }
    override fun close(){data.close()}
}

/** Two-pass conversion. Full authentication before creating the source; second
 * pass also authenticates to EOF. Existing archive import is the atomic sink.
 * Each lane becomes independent 16 kHz mono PCM WAV on the shared timeline. */
internal object PcmJournalWav {
    private const val RATE=16000
    private const val MAX_SAMPLES=4L*60*60*RATE
    private const val NANOS_PER_SAMPLE=62500L
    private const val MAX_CLEAR=1L*1024*1024*1024
    private data class Plan(val origin:Long,val samples:Long,val info:PcmJournalInfo)
    private fun reader(root:Path,id:UUID,key:SecretKey,guard:()->Unit):PcmJournalReader {
        val path=root.resolve("$id.pcm.enc")
        if(!Files.isRegularFile(path,java.nio.file.LinkOption.NOFOLLOW_LINKS))throw IOException("Journal missing")
        return PcmJournalReader(ChunkDecryptingInput(Files.newInputStream(path),key,
            "dp-call-pcm-journal-v1:$id".toByteArray(Charsets.UTF_8),MAX_CLEAR,guard),guard)
    }
    private fun sampleCount(f:PcmFrame)=((f.frames.toLong()*RATE+f.sampleRate/2)/f.sampleRate).coerceAtLeast(1).toInt()
    private fun start(f:PcmFrame,origin:Long):Long{
        val delta=try{Math.subtractExact(f.timestampNanos,origin)}catch(e:ArithmeticException){throw IOException("PCM timeline overflow",e)}
        if(delta<0)throw IOException("PCM timeline changed")
        return delta/NANOS_PER_SAMPLE
    }
    private fun plan(root:Path,id:UUID,key:SecretKey,guard:()->Unit):Plan {
        val scratch=ByteArray(3840)
        var origin:Long?=null
        // latest timestamp + frame duration in each direction; overlapping frames
        // may have an earlier but longer end, so retain maximum end for every lane.
        var maxEnd:Long?=null
        try{
            reader(root,id,key,guard).use{r->
                while(true){
                    val f=r.next(scratch)?:break
                    origin=minOf(origin?:f.timestampNanos,f.timestampNanos)
                    val end=try{Math.addExact(f.timestampNanos,sampleCount(f)*NANOS_PER_SAMPLE)}
                    catch(e:ArithmeticException){throw IOException("PCM timeline overflow",e)}
                    maxEnd=maxOf(maxEnd?:end,end)
                    scratch.fill(0)
                }
                val first=origin?:throw IOException("Empty PCM journal")
                val delta=try{Math.subtractExact(maxEnd!!,first)}catch(e:ArithmeticException){throw IOException("PCM timeline overflow",e)}
                val samples=delta/NANOS_PER_SAMPLE
                if(samples !in 1..MAX_SAMPLES)throw IOException("PCM timeline exceeds limit")
                return Plan(first,samples,r.info(samples*1000/RATE))
            }
        }finally{scratch.fill(0)}
    }
    fun inspect(root:Path,id:UUID,key:SecretKey,guard:()->Unit):PcmJournalInfo = plan(root,id,key,guard).info
    fun source(root:Path,id:UUID,key:SecretKey,direction:PcmDirection,guard:()->Unit):Pair<PcmJournalInfo,AudioSource>{
        val p=plan(root,id,key,guard)
        if((if(direction==PcmDirection.LOCAL)p.info.localFrames else p.info.remoteFrames)==0L)
            throw IOException("Requested audio lane is empty")
        val name="P2P-$id-${if(direction==PcmDirection.LOCAL)"local" else "remote"}.wav"
        return p.info to AudioSource(name,44+p.samples*2,open={
            guard();WavInput(reader(root,id,key,guard),p,direction,guard)
        })
    }
    private fun header(samples:Long):ByteArray {
        val bytes=(samples*2).toInt()
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(36+bytes)
            .put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(16)
            .putShort(1).putShort(1).putInt(RATE).putInt(RATE*2)
            .putShort(2).putShort(16).put("data".toByteArray(Charsets.US_ASCII)).putInt(bytes).array()
    }
    private class WavInput(private val reader:PcmJournalReader,private val plan:Plan,
                           private val direction:PcmDirection,private val guard:()->Unit):InputStream(){
        private val scratch=ByteArray(3840)
        private val converted=ByteArray(640)
        private val header=header(plan.samples)
        private var headerOffset=0
        private var position=0L // output samples already scheduled
        private var silenceBytes=0L
        private var pcmAt=0
        private var pcmEnd=0
        private var ended=false
        private var closed=false
        private val one=ByteArray(1)
        private fun mono(index:Int,channels:Int):Int{
            var sum=0
            for(c in 0 until channels){
                val i=(index*channels+c)*2
                sum+=((scratch[i].toInt() and 255) or (scratch[i+1].toInt() shl 8)).toShort().toInt()
            }
            return sum/channels
        }
        private fun prepare():Boolean {
            if(ended)return false
            while(true){
                val f=reader.next(scratch)
                if(f==null){
                    if(reader.info(plan.info.durationMs)!=plan.info)throw IOException("PCM journal changed")
                    silenceBytes=(plan.samples-position)*2
                    position=plan.samples;ended=true
                    return silenceBytes>0
                }
                try{
                    val at=start(f,plan.origin)
                    val n=sampleCount(f)
                    if(at>plan.samples || n.toLong()>plan.samples-at)throw IOException("PCM timeline changed")
                    if(f.direction!=direction)continue
                    val skip=(position-at).coerceIn(0,n.toLong()).toInt()
                    if(skip==n)continue
                    silenceBytes=(at-position).coerceAtLeast(0)*2
                    pcmAt=0;pcmEnd=(n-skip)*2
                    for(i in skip until n){
                        val phase=i.toLong()*f.sampleRate
                        val left=(phase/RATE).toInt().coerceAtMost(f.frames-1)
                        val right=minOf(left+1,f.frames-1)
                        val weight=phase%RATE
                        val sample=(mono(left,f.channels)*(RATE-weight)+mono(right,f.channels)*weight)/RATE
                        val j=(i-skip)*2
                        converted[j]=sample.toByte();converted[j+1]=(sample.toInt() shr 8).toByte()
                    }
                    position=at+n
                    return true
                }finally{scratch.fill(0)}
            }
        }
        override fun read():Int{
            val n=read(one,0,1)
            return if(n<0)-1 else one[0].toInt() and 255
        }
        override fun read(b:ByteArray,off:Int,len:Int):Int {
            check(!closed)
            require(off>=0 && len>=0 && off<=b.size-len)
            if(len==0)return 0
            guard()
            var written=0
            while(written<len){
                guard()
                val dest=off+written
                val n=when{
                    headerOffset<header.size->minOf(len-written,header.size-headerOffset).also{
                        header.copyInto(b,dest,headerOffset,headerOffset+it);headerOffset+=it
                    }
                    silenceBytes>0->minOf((len-written).toLong(),silenceBytes).toInt().also{
                        b.fill(0,dest,dest+it);silenceBytes-=it
                    }
                    pcmAt<pcmEnd->minOf(len-written,pcmEnd-pcmAt).also{
                        converted.copyInto(b,dest,pcmAt,pcmAt+it)
                        converted.fill(0,pcmAt,pcmAt+it);pcmAt+=it
                    }
                    else->{if(!prepare())break;continue}
                }
                written+=n
            }
            return if(written==0)-1 else written
        }
        override fun close(){
            if(closed)return
            closed=true;scratch.fill(0);converted.fill(0);one.fill(0);reader.close()
        }
    }
}
